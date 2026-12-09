package ru.geolink.server;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

@RestController
@RequestMapping("/api")
public class Accounts {
    record Credentials(String login, String password) {}
    record Session(String login, String token) {}
    private final JdbcTemplate db;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(11);
    private final SecureRandom random = new SecureRandom();
    Accounts(JdbcTemplate db) { this.db = db; }

    @GetMapping("/health") public Map<String,String> health() {
        db.queryForObject("select 1", Integer.class);
        return Map.of("service","GeoLink", "status","ok");
    }
    static ResponseStatusException error(HttpStatus status,String message) { return new ResponseStatusException(status,message); }
    static String login(String value) { return value == null ? "" : value.strip().toLowerCase(Locale.ROOT); }
    @PostMapping("/register") @Transactional public Session register(@RequestBody Credentials form) {
        String name = login(form.login());
        if(!name.matches("[a-zа-яё0-9_]{3,32}")) throw error(HttpStatus.BAD_REQUEST,"Логин должен содержать 3–32 буквы, цифры или подчёркивания.");
        String password = form.password();
        if(password==null || password.length()<8 || password.getBytes(StandardCharsets.UTF_8).length>72)
            throw error(HttpStatus.BAD_REQUEST,"Пароль должен содержать от 8 символов и занимать до 72 байт.");
        var ids = db.queryForList("insert into members(login,password_hash) values (?,?) on conflict do nothing returning id",Long.class,name,encoder.encode(password));
        if(ids.isEmpty()) throw error(HttpStatus.CONFLICT,"Этот логин уже занят.");
        return issue(ids.getFirst(),name);
    }
    @PostMapping("/login") @Transactional public Session signIn(@RequestBody Credentials form) {
        String name=login(form.login());
        var rows=db.queryForList("select id,password_hash from members where login=?",name);
        if(rows.isEmpty() || form.password()==null || form.password().getBytes(StandardCharsets.UTF_8).length>72 ||
                !encoder.matches(form.password(),(String)rows.getFirst().get("password_hash")))
            throw error(HttpStatus.UNAUTHORIZED,"Проверьте логин и пароль.");
        return issue((Long)rows.getFirst().get("id"),name);
    }
    private Session issue(long id,String name) {
        byte[] bytes=new byte[32]; random.nextBytes(bytes);
        String token=HexFormat.of().formatHex(bytes);
        db.update("delete from sessions where expires_at <= now()");
        db.update("insert into sessions values (?,?, now()+interval '7 days')",hash(token),id);
        return new Session(name,token);
    }
    private String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII))); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private String tokenHash(String header) {
        if(header==null || !header.matches("Bearer [0-9a-f]{64}")) throw error(HttpStatus.UNAUTHORIZED,"Войдите в аккаунт.");
        return hash(header.substring(7));
    }
    long member(String header) {
        return db.queryForList("select member_id from sessions where token_hash=? and expires_at>now()",Long.class,tokenHash(header))
                .stream().findFirst().orElseThrow(() -> error(HttpStatus.UNAUTHORIZED,"Сеанс завершён. Войдите снова."));
    }
    @PostMapping("/logout") public void logout(@RequestHeader(value="Authorization",required=false) String header) {
        db.update("delete from sessions where token_hash=?",tokenHash(header));
    }
}
