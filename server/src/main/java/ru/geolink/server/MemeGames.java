package ru.geolink.server;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import javax.sound.sampled.*;
import java.io.*;
import java.util.*;
import static org.springframework.http.HttpStatus.*;
import static ru.geolink.server.Accounts.error;

@RestController
@RequestMapping("/api/games")
@Transactional
public class MemeGames {
    record Room(long id,long host,String phase,int game,int round,long entry) {}
    record Move(int game,int round,long entry,long player,Boolean funny,Double lat,Double lon,String caption,byte[] image,byte[] sound) {}
    private final Accounts accounts;
    private final JdbcTemplate db;
    MemeGames(Accounts accounts,JdbcTemplate db){this.accounts=accounts;this.db=db;}

    private Room lock(long id){
        return db.query("select * from meme_rooms where id=? for update",(rs,i)->new Room(id,rs.getLong("host"),rs.getString("phase"),
                rs.getInt("game_no"),rs.getInt("round_no"),rs.getLong("current_entry")),id).stream().findFirst()
                .orElseThrow(()->error(NOT_FOUND,"Комната закрыта."));
    }
    private int count(String sql,Object... args){return db.queryForObject(sql,Integer.class,args);}
    private int players(long id){return count("select count(*) from meme_seats where room=? and status='joined'",id);}
    private void require(boolean ok,String message){if(!ok)throw error(CONFLICT,message);}
    private void joined(long id,long player){
        if(count("select count(*) from meme_seats where room=? and player=? and status='joined'",id,player)==0)
            throw error(FORBIDDEN,"Сначала войдите в комнату.");
    }
    private void host(Room room,long player){if(room.host()!=player)throw error(FORBIDDEN,"Это действие доступно лидеру.");}
    @PostMapping public Map<String,Long> create(@RequestHeader("Authorization") String auth){
        long user=accounts.member(auth);
        long id=db.queryForObject("insert into meme_rooms(host) values (?) returning id",Long.class,user);
        require(db.update("insert into meme_seats values (?,?,'joined') on conflict do nothing",id,user)==1,"Сначала выйдите из текущей комнаты.");
        return Map.of("id",id);
    }
    @GetMapping public Map<String,Object> home(@RequestHeader("Authorization") String auth){
        long user=accounts.member(auth);
        var out=new HashMap<String,Object>();
        out.put("invites",db.queryForList("select r.id,m.login from meme_seats s join meme_rooms r on r.id=s.room join members m on m.id=r.host where s.player=? and s.status='invited' and r.phase='lobby' order by r.id",user));
        var ids=db.queryForList("select room from meme_seats where player=? and status='joined'",Long.class,user);
        if(!ids.isEmpty()){
            var room=lock(ids.getFirst());
            if(count("select count(*) from meme_seats where room=? and player=? and status='joined'",room.id(),user)==0)return out;
            if(room.phase().equals("reveal") && count("select count(*) from meme_rooms where id=? and reveal_until<=now()",room.id())==1){
                advance(room);room=lock(room.id());
            }
            out.put("room",view(room,user));
        }
        return out;
    }
    private Map<String,Object> view(Room r,long user){
        var out=new LinkedHashMap<String,Object>();
        out.put("id",r.id());out.put("leader",r.host()==user);out.put("phase",r.phase());out.put("game",r.game());out.put("round",r.round());
        out.put("players",db.queryForList("select m.id,m.login,s.status from meme_seats s join members m on m.id=s.player where room=? order by m.login",r.id()));
        switch(r.phase()){
            case "lobby" -> {
                if(r.host()==user)out.put("friends",db.queryForList("""
                    select m.id,m.login from friendships f join members m on m.id=case when f.low_id=? then f.high_id else f.low_id end
                    where ? in (f.low_id,f.high_id) and f.accepted and not exists(select 1 from meme_seats s where s.room=? and s.player=m.id) order by m.login
                    """,user,user,r.id()));
            }
            case "draft" -> {
                out.put("ready",count("select count(*) from meme_entries where room=? and round_no=?",r.id(),r.round()));
                out.put("submitted",count("select count(*) from meme_entries where room=? and round_no=? and author=?",r.id(),r.round(),user)>0);
            }
            case "vote","reveal" -> {
                boolean reveal=r.phase().equals("reveal");
                out.put("entry",db.queryForMap("select e.id,lat,lon,caption,author=? as mine,case when ? then m.login else '' end as author from meme_entries e join members m on m.id=e.author where e.id=?",user,reveal,r.entry()));
                out.put("voted",count("select count(*) from meme_votes where entry=? and voter=?",r.entry(),user)>0);
                out.put("votes",count("select count(*) from meme_votes where entry=?",r.entry()));
                if(reveal)out.put("funny",count("select count(*) from meme_votes where entry=? and funny",r.entry()));
            }
            case "tie","result" -> {
                var board=board(r.id());out.put("board",board);
                var best=bestEntries(r.id());
                out.put("best",best.getFirst());
                if(r.phase().equals("tie")){
                    out.put("choices",contenders(board,best));
                    out.put("me",user);
                    out.put("voted",count("select count(*) from meme_final_votes where room=? and voter=?",r.id(),user)>0);
                    out.put("votes",count("select count(*) from meme_final_votes where room=?",r.id()));
                }
            }
        }
        return out;
    }
    private List<Map<String,Object>> board(long id){
        return db.queryForList("""
            select m.id,m.login,count(v.entry) filter(where v.funny) as funny,count(v.entry) filter(where not v.funny) as nope,
            (select count(*) from meme_final_votes f join meme_entries x on x.id=f.entry where f.room=? and x.author=m.id) as bonus
            from meme_seats s join members m on m.id=s.player left join meme_entries e on e.room=s.room and e.author=m.id
            left join meme_votes v on v.entry=e.id where s.room=? and s.status<>'invited' group by m.id order by funny desc,bonus desc,m.login
            """,id,id);
    }
    private List<Map<String,Object>> bestEntries(long id){
        return db.queryForList("""
            select e.id,e.author as player,m.login,e.caption,e.lat,e.lon,count(v.entry) filter(where v.funny) as funny
            from meme_entries e join members m on m.id=e.author left join meme_votes v on v.entry=e.id where e.room=?
            group by e.id,m.login order by funny desc,e.id
            """,id);
    }
    private List<Map<String,Object>> contenders(List<Map<String,Object>> board,List<Map<String,Object>> best){
        var result=new ArrayList<Map<String,Object>>();
        for(var player:board){
            if(!player.get("funny").equals(board.getFirst().get("funny")))break;
            best.stream().filter(e->e.get("player").equals(player.get("id"))).findFirst().ifPresent(result::add);
        }
        return result;
    }
    @PostMapping("/{id}/{action}") public void move(@RequestHeader("Authorization") String auth,@PathVariable long id,@PathVariable String action,@RequestBody Move m){
        long user=accounts.member(auth);var r=lock(id);
        if(action.equals("join")||action.equals("decline")){
            require(r.phase().equals("lobby"),"Игра уже началась.");
            if(action.equals("decline"))db.update("delete from meme_seats where room=? and player=? and status='invited'",id,user);
            else {
                require(count("select count(*) from meme_seats where player=? and status='joined'",user)==0,"Сначала выйдите из своей комнаты.");
                require(db.update("update meme_seats set status='joined' where room=? and player=? and status='invited'",id,user)==1,"Приглашение недоступно.");
            }
            return;
        }
        joined(id,user);
        require(m.game()==r.game(),"Матч уже сменился.");
        switch(action){
            case "invite" -> {
                host(r,user);require(r.phase().equals("lobby"),"Матч уже начался.");
                require(count("select count(*) from meme_seats where room=?",id)<12,"Комната заполнена.");
                require(count("select count(*) from friendships where low_id=least(?,?) and high_id=greatest(?,?) and accepted",user,m.player(),user,m.player())==1,"Пригласить можно друга.");
                db.update("insert into meme_seats values (?,?,'invited') on conflict do nothing",id,m.player());
            }
            case "start" -> {
                host(r,user);require(r.phase().equals("lobby")&&players(id)>=2,"Нужны хотя бы два участника.");
                db.update("delete from meme_seats where room=? and status='invited'",id);
                db.update("update meme_rooms set phase='draft' where id=?",id);
            }
            case "submit" -> submit(r,user,m);
            case "vote" -> {
                require(r.phase().equals("vote")&&r.entry()==m.entry()&&m.funny()!=null,"Голосование за эту точку закончилось.");
                require(count("select count(*) from meme_entries where id=? and author<>?",r.entry(),user)==1,"Нельзя голосовать за свой мем.");
                db.update("insert into meme_votes values (?,?,?) on conflict do nothing",r.entry(),user,m.funny());
                if(count("select count(*) from meme_votes where entry=?",r.entry())==players(id)-1)
                    db.update("update meme_rooms set phase='reveal',reveal_until=now()+interval '5 seconds' where id=?",id);
            }
            case "final-vote" -> {
                require(r.phase().equals("tie"),"Финальное голосование завершено.");
                require(contenders(board(id),bestEntries(id)).stream().anyMatch(e->e.get("id").equals(m.entry())&&!e.get("player").equals(user)),"Выберите мем другого финалиста.");
                db.update("insert into meme_final_votes values (?,?,?) on conflict do nothing",id,user,m.entry());
                if(count("select count(*) from meme_final_votes where room=?",id)==players(id))db.update("update meme_rooms set phase='result' where id=?",id);
            }
            case "rematch" -> {
                host(r,user);require(r.phase().equals("result")&&players(id)>=2,"Для реванша нужны два игрока.");
                db.update("delete from meme_entries where room=?",id);
                db.update("delete from meme_seats where room=? and status='left'",id);
                db.update("update meme_rooms set phase='draft',round_no=1,game_no=game_no+1,current_entry=null,reveal_until=null where id=?",id);
            }
            case "leave" -> leave(r,user);
            default -> throw error(NOT_FOUND,"Неизвестное действие.");
        }
    }
    private void leave(Room r,long user){
        if(!Set.of("lobby","result").contains(r.phase())||players(r.id())==1){
            db.update("delete from meme_rooms where id=?",r.id());return;
        }
        if(r.phase().equals("lobby"))db.update("delete from meme_seats where room=? and player=?",r.id(),user);
        else db.update("update meme_seats set status='left' where room=? and player=?",r.id(),user);
        if(r.host()==user)db.update("update meme_rooms set host=(select min(player) from meme_seats where room=? and status='joined') where id=?",r.id(),r.id());
    }
    private void submit(Room r,long user,Move m){
        require(r.phase().equals("draft")&&r.round()==m.round(),"Раунд уже сменился.");
        if(m.lat()==null||m.lon()==null||!Double.isFinite(m.lat())||!Double.isFinite(m.lon())||Math.abs(m.lat())>85.052||Math.abs(m.lon())>180||
                m.caption()==null||m.caption().isBlank()||m.caption().length()>360||m.image()==null||m.image().length==0)throw error(BAD_REQUEST,"Выберите точку, картинку и подпись до 360 символов.");
        Photos.validate(m.image(),true);
        if(m.sound()!=null)validateSound(m.sound());
        db.update("insert into meme_entries(room,round_no,author,lat,lon,caption,image,sound) values (?,?,?,?,?,?,?,?) on conflict do nothing",
                  r.id(),r.round(),user,m.lat(),m.lon(),m.caption().strip(),m.image(),m.sound());
        if(count("select count(*) from meme_entries where room=? and round_no=?",r.id(),r.round())==players(r.id()))advance(r);
    }
    private static void validateSound(byte[] data){
        try{
            if(data.length>2_000_000||data.length<44)throw new IOException();
            var f=AudioSystem.getAudioFileFormat(new ByteArrayInputStream(data));
            var a=f.getFormat();
            if(!AudioFileFormat.Type.WAVE.equals(f.getType())||!(a.getEncoding().equals(AudioFormat.Encoding.PCM_SIGNED)||a.getEncoding().equals(AudioFormat.Encoding.PCM_UNSIGNED))
                    ||a.getChannels()<1||a.getChannels()>2||a.getSampleRate()<8000||a.getSampleRate()>48000||
                    !(a.getSampleSizeInBits()==8||a.getSampleSizeInBits()==16)||f.getFrameLength()<=0||f.getFrameLength()>5*a.getFrameRate())throw new IOException();
        }catch(IOException|UnsupportedAudioFileException ex){throw error(BAD_REQUEST,"Выберите PCM WAV до 5 секунд, 8 или 16 бит, 8–48 кГц.");}
    }
    private void advance(Room r){
        var next=db.queryForList("select id from meme_entries where room=? and round_no=? and not shown order by random() limit 1",Long.class,r.id(),r.round());
        if(!next.isEmpty()){
            long entry=next.getFirst();
            db.update("update meme_entries set shown=true where id=?",entry);
            db.update("update meme_rooms set phase='vote',current_entry=? where id=?",entry,r.id());
        }else if(r.round()<3)db.update("update meme_rooms set phase='draft',round_no=round_no+1,current_entry=null where id=?",r.id());
        else {
            var board=board(r.id());
            boolean tie=board.get(0).get("funny").equals(board.get(1).get("funny"));
            db.update("update meme_rooms set phase=?,current_entry=null where id=?",tie?"tie":"result",r.id());
        }
    }
    @GetMapping("/{id}/media/{entry}") public Map<String,Object> media(@RequestHeader("Authorization") String auth,@PathVariable long id,@PathVariable long entry){
        joined(id,accounts.member(auth));
        return db.queryForList("select image,sound from meme_entries where id=? and room=? and shown",entry,id)
                .stream().findFirst().orElseThrow(()->error(NOT_FOUND,"Этот мем ещё не открыт."));
    }
}
