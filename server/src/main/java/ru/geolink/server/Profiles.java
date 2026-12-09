package ru.geolink.server;

import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static org.springframework.http.HttpStatus.*;
import static ru.geolink.server.Accounts.error;

@RestController
@RequestMapping("/api")
public class Profiles {
    record Edit(String bio, byte[] avatar, boolean removeAvatar) {}
    record Upload(byte[] photo) {}
    private final Accounts accounts;
    private final JdbcTemplate db;
    Profiles(Accounts accounts,JdbcTemplate db){this.accounts=accounts;this.db=db;}

    private Map<String,Object> member(long viewer,long id) {
        var rows=db.queryForList("""
            select m.id,m.login,m.bio,(m.avatar is not null) as avatar from members m where m.id=? and
            (m.id=? or exists(select 1 from friendships f where f.low_id=least(m.id,cast(? as bigint))
            and f.high_id=greatest(m.id,cast(? as bigint)) and f.accepted))
            """,id,viewer,viewer,viewer);
        if(rows.isEmpty())throw error(NOT_FOUND,"Профиль недоступен.");
        return rows.getFirst();
    }
    private Map<String,Object> details(long viewer,long id){
        var result=member(viewer,id);
        result.put("places",db.queryForList("select "+Places.COLUMNS+" from places p join members m on m.id=p.owner_id where p.owner_id=? and "+SharedMap.VISIBLE+" order by p.id desc",id,viewer,viewer,viewer,viewer));
        result.put("photos",db.queryForList("select id from profile_photos where member_id=? order by id desc",Long.class,id));
        return result;
    }
    @GetMapping("/profile") public Map<String,Object> own(@RequestHeader(value="Authorization",required=false) String auth){
        long me=accounts.member(auth);return details(me,me);
    }
    @GetMapping("/profiles/{id}") public Map<String,Object> other(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id){
        return details(accounts.member(auth),id);
    }
    @PostMapping("/profile") public void update(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Edit edit){
        long me=accounts.member(auth);String bio=Objects.toString(edit.bio(),"").strip();
        if(bio.length()>1000)throw error(BAD_REQUEST,"Описание должно быть до 1000 символов.");
        if(edit.avatar()!=null){
            Photos.validate(edit.avatar());db.update("update members set bio=?,avatar=? where id=?",bio,edit.avatar(),me);
        }else if(edit.removeAvatar())db.update("update members set bio=?,avatar=null where id=?",bio,me);
        else db.update("update members set bio=? where id=?",bio,me);
    }
    @GetMapping("/profiles/{id}/avatar") public ResponseEntity<byte[]> avatar(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id){
        member(accounts.member(auth),id);
        var bytes=db.queryForObject("select avatar from members where id=?",byte[].class,id);
        if(bytes==null)throw error(NOT_FOUND,"Аватар не задан.");
        return Photos.response(bytes);
    }
    @PostMapping("/profile/photos") public Map<String,Long> add(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Upload upload) throws java.io.IOException {
        long me=accounts.member(auth);if(upload.photo()==null)throw error(BAD_REQUEST,"Выберите фото.");
        Photos.validate(upload.photo());
        return Map.of("id",db.queryForObject("insert into profile_photos(member_id,photo,thumbnail) values (?,?,?) returning id",Long.class,me,upload.photo(),Photos.thumbnail(upload.photo())));
    }
    @GetMapping("/profiles/{id}/photos/{photo}/{size:thumb|image}") public ResponseEntity<byte[]> read(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@PathVariable long photo,@PathVariable String size){
        member(accounts.member(auth),id);
        String column="thumb".equals(size)?"thumbnail":"photo";
        var bytes=db.queryForList("select "+column+" from profile_photos where id=? and member_id=?",byte[].class,photo,id)
                .stream().findFirst().orElseThrow(()->error(NOT_FOUND,"Фото не найдено."));
        return Photos.response(bytes);
    }
    @DeleteMapping("/profile/photos/{id}") public void remove(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id){
        if(db.update("delete from profile_photos where id=? and member_id=?",id,accounts.member(auth))==0)throw error(NOT_FOUND,"Фото не найдено.");
    }
}
