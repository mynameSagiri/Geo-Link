package ru.geolink.server;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.*;
import static org.springframework.http.HttpStatus.*;
import static ru.geolink.server.Accounts.error;

@RestController
@RequestMapping("/api")
public class SharedMap {
    // The same read rule applies to markers, original photos, thumbnails and comments.
    static final String VISIBLE = """
        (p.owner_id=? or exists(select 1 from deliveries d where d.place_id=p.id and d.recipient=?)
         or (p.published and exists(select 1 from friendships f where f.accepted
             and f.low_id=least(p.owner_id,cast(? as bigint)) and f.high_id=greatest(p.owner_id,cast(? as bigint)))))
        """;
    private final JdbcTemplate db;
    private final Accounts accounts;
    private String revision=UUID.randomUUID().toString();
    SharedMap(JdbcTemplate db,Accounts accounts) {this.db=db;this.accounts=accounts;}

    void changed() {
        if(TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                @Override public void afterCommit(){signal();}
            });
        } else signal();
    }
    private synchronized void signal(){revision=UUID.randomUUID().toString();notifyAll();}
    private synchronized String next(String last) throws InterruptedException {
        if(revision.equals(last)) wait(9000);
        return revision;
    }
    @GetMapping("/map/{last}")
    public Map<String,Object> map(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable String last) throws InterruptedException {
        long user=accounts.member(auth);
        String current=next(last);
        if(last.equals(current)) return Map.of("revision",current);
        var rows=db.queryForList("select "+Places.COLUMNS+",c.id as comment_id,c.body,u.login as author from places p join members m on m.id=p.owner_id " +
                "left join lateral (select id,body,author_id from place_comments where place_id=p.id order by id desc limit 6) c on true " +
                "left join members u on u.id=c.author_id where "+VISIBLE+" order by p.id,c.id",user,user,user,user);
        var markers=new LinkedHashMap<Long,Map<String,Object>>();
        for(var row:rows) {
            Long id=(Long)row.get("id");
            Object comment=row.remove("comment_id"), body=row.remove("body"), author=row.remove("author");
            var marker=markers.computeIfAbsent(id,k->{row.put("comments",new ArrayList<>());return row;});
            if(comment!=null) {
                @SuppressWarnings("unchecked") var items=(List<Map<String,Object>>)marker.get("comments");
                items.add(Map.of("id",comment,"author",author,"body",body));
            }
        }
        return Map.of("revision",current,"places",markers.values(),"friends",Friends.rows(db,user));
    }
    @PostMapping("/places/{place}/publish")
    public void publish(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long place) {
        if(db.update("update places set published=true where id=? and owner_id=?",place,accounts.member(auth))==0)
            throw error(NOT_FOUND,"Место не найдено.");
        changed();
    }
    record Comment(String body) {}
    @PostMapping("/places/{place}/comments")
    public Map<String,Long> comment(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long place,@RequestBody Comment comment) {
        long user=accounts.member(auth);
        String body=comment.body()==null?"":comment.body().strip();
        if(body.isEmpty()||body.length()>300) throw error(BAD_REQUEST,"Введите сообщение длиной до 300 символов.");
        var ids=db.queryForList("insert into place_comments(place_id,author_id,body) select p.id,?,? from places p where p.id=? and "+VISIBLE+" returning id",
                Long.class,user,body,place,user,user,user,user);
        if(ids.isEmpty()) throw error(NOT_FOUND,"Место не найдено.");
        changed();return Map.of("id",ids.getFirst());
    }
    @GetMapping("/places/{place}/comments")
    public List<Map<String,Object>> comments(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long place) {
        long user=accounts.member(auth);
        if(db.queryForList("select 1 from places p where p.id=? and "+VISIBLE,Integer.class,place,user,user,user,user).isEmpty())
            throw error(NOT_FOUND,"Место не найдено.");
        return db.queryForList("select c.id,m.login as author,c.body from place_comments c join members m on m.id=c.author_id where c.place_id=? order by c.id",place);
    }
}
