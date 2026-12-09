package ru.geolink.server;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.http.HttpStatus.*;
import static ru.geolink.server.Accounts.error;
import java.util.*;

@RestController
@RequestMapping("/api/friends")
public class Friends {
    record Invitation(String login) {}
    private final JdbcTemplate db;
    private final Accounts accounts;
    private final SharedMap shared;
    Friends(JdbcTemplate db,Accounts accounts,SharedMap shared) { this.db=db; this.accounts=accounts; this.shared=shared; }
    @GetMapping public List<Map<String,Object>> list(@RequestHeader(value="Authorization",required=false) String auth) {
        return rows(db,accounts.member(auth));
    }
    static List<Map<String,Object>> rows(JdbcTemplate db,long id) {
        return db.queryForList("""
            select m.id,m.login,case when f.accepted then 'friend' when f.inviter=? then 'outgoing' else 'incoming' end as status
            from friendships f join members m on m.id=case when f.low_id=? then f.high_id else f.low_id end
            where ? in (f.low_id,f.high_id) order by m.login
            """,id,id,id);
    }
    @PostMapping @Transactional public void invite(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Invitation form) {
        long id=accounts.member(auth);
        long other=db.queryForList("select id from members where login=?",Long.class,Accounts.login(form.login())).stream()
                .findFirst().orElseThrow(() -> error(NOT_FOUND,"Пользователь с таким логином не найден."));
        if(id==other) throw error(BAD_REQUEST,"Укажите логин другого пользователя.");
        if(db.update("insert into friendships(low_id,high_id,inviter) values (?,?,?) on conflict do nothing",Math.min(id,other),Math.max(id,other),id)==0)
            throw error(CONFLICT,"Проверьте список друзей и заявок. Связь уже существует.");
        shared.changed();
    }
    @PostMapping("/{other}/accept") public void accept(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long other) {
        long id=accounts.member(auth);
        if(db.update("update friendships set accepted=true where low_id=? and high_id=? and inviter=? and not accepted",
                Math.min(id,other), Math.max(id,other),other)==0) throw error(NOT_FOUND,"Входящая заявка не найдена.");
        shared.changed();
    }
}
