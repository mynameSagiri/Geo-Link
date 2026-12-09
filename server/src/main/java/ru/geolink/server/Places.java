package ru.geolink.server;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.http.HttpStatus.*;
import static ru.geolink.server.Accounts.error;
import java.util.*;
import java.io.*;
import javax.imageio.ImageIO;

@RestController
@RequestMapping("/api")
public class Places {
    record Draft(String title,String description,Double lat,Double lon,byte[] photo,Boolean published,List<byte[]> photos) {}
    record Upload(List<byte[]> photos) {}
    private final JdbcTemplate db;
    private final Accounts accounts;
    static final String COLUMNS = "p.id,p.title,p.description,p.lat,p.lon,p.published,(p.photo is not null) as photo,m.login as owner,p.owner_id,"+
            "(select string_agg(g.id::text,',' order by g.id) from place_images g where g.place_id=p.id) as extra_frames";
    private final SharedMap shared;
    Places(JdbcTemplate db,Accounts accounts,SharedMap shared) { this.db=db; this.accounts=accounts; this.shared=shared; }

    @PostMapping("/places") @Transactional public Map<String,Long> create(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Draft d) {
        long id=accounts.member(auth);
        String title=d.title()==null?"":d.title().strip(), description=d.description()==null?"":d.description().strip();
        if(title.isEmpty()||title.length()>100||description.length()>2000) throw error(BAD_REQUEST,"Введите название до 100 символов и описание до 2000.");
        if(d.lat()==null||d.lon()==null||!Double.isFinite(d.lat())||!Double.isFinite(d.lon())||Math.abs(d.lat())>90||Math.abs(d.lon())>180)
            throw error(BAD_REQUEST,"Координаты вне диапазона.");
        if(d.photo()!=null && d.photos()!=null)throw error(BAD_REQUEST,"Передайте одну галерею.");
        var images=d.photos()!=null?d.photos():d.photo()==null?List.<byte[]>of():List.of(d.photo());
        validateBatch(images);
        long place=db.queryForObject("insert into places(owner_id,title,description,lat,lon,photo,published) values (?,?,?,?,?,?,?) returning id",
                Long.class,id,title,description,d.lat(),d.lon(),images.isEmpty()?null:images.getFirst(),Boolean.TRUE.equals(d.published()));
        insertExtras(place,images,1);
        shared.changed();
        return Map.of("id",place);
    }
    private void validateBatch(List<byte[]> images){
        if(images==null||images.size()>8)throw error(BAD_REQUEST,"Выберите до 8 фотографий за раз.");
        for(byte[] image:images){
            if(image==null)throw error(BAD_REQUEST,"Не удалось прочитать фотографию.");
            Photos.validate(image,true);
        }
    }
    private void insertExtras(long place,List<byte[]> images,int start){
        for(int i=start;i<images.size();i++){
            byte[] photo=images.get(i);
            try{db.update("insert into place_images(place_id,photo,thumbnail) values (?,?,?)",place,photo,Photos.thumbnail(photo));}
            catch(IOException ex){throw error(BAD_REQUEST,"Не удалось подготовить фотографию.");}
        }
    }
    @PostMapping("/places/{place}/gallery") @Transactional
    public void append(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long place,@RequestBody Upload upload){
        long me=accounts.member(auth);
        var covers=db.queryForList("select photo is not null from places where id=? and owner_id=? for update",Boolean.class,place,me);
        if(covers.isEmpty())throw error(NOT_FOUND,"Место не найдено.");
        var images=upload.photos();validateBatch(images);
        if(images.isEmpty())throw error(BAD_REQUEST,"Выберите фотографии.");
        boolean hasCover=covers.getFirst();
        if(!hasCover)db.update("update places set photo=?,thumbnail=null where id=?",images.getFirst(),place);
        insertExtras(place,images,hasCover?0:1);shared.changed();
    }
    @GetMapping("/places/{place}/gallery/{frame}/{size:thumb|image}")
    public ResponseEntity<byte[]> frame(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long place,@PathVariable long frame,@PathVariable String size){
        long viewer=accounts.member(auth);String column=size.equals("thumb")?"g.thumbnail":"g.photo";
        byte[] bytes=db.queryForList("select "+column+" from place_images g join places p on p.id=g.place_id where p.id=? and g.id=? and "+
                SharedMap.VISIBLE,byte[].class,place,frame,viewer,viewer,viewer,viewer).stream().findFirst().orElseThrow(()->error(NOT_FOUND,"Кадр не найден."));
        return Photos.response(bytes);
    }
    @DeleteMapping("/places/{place}") @Transactional
    public void remove(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long place) {
        long me=accounts.member(auth);
        if(db.queryForList("select id from places where id=? and owner_id=? for update",Long.class,place,me).isEmpty())
            throw error(NOT_FOUND,"Место не найдено.");
        db.update("delete from deliveries where place_id=?",place);
        db.update("delete from places where id=? and owner_id=?",place,me);
        shared.changed();
    }
    @GetMapping("/places") public List<Map<String,Object>> mine(@RequestHeader(value="Authorization",required=false) String auth) {
        return db.queryForList("select "+COLUMNS+" from places p join members m on m.id=p.owner_id where p.owner_id=? order by p.id desc",accounts.member(auth));
    }
    @GetMapping("/inbox") public List<Map<String,Object>> inbox(@RequestHeader(value="Authorization",required=false) String auth) {
        return db.queryForList("select "+COLUMNS+" from deliveries d join places p on p.id=d.place_id join members m on m.id=p.owner_id where d.recipient=? order by d.sent_at desc",accounts.member(auth));
    }
    @GetMapping("/places/{place}/photo") public ResponseEntity<byte[]> photo(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long place) {
        long id=accounts.member(auth);
        var data=readPhoto(place,id);
        return Photos.response(data);
    }
    private byte[] readPhoto(long place,long id) {
        return db.queryForList("select p.photo from places p where p.id=? and p.photo is not null and "+SharedMap.VISIBLE,byte[].class,place,id,id,id,id)
                .stream().findFirst().orElseThrow(()->error(NOT_FOUND,"Фотография не найдена."));
    }
    @GetMapping("/places/{place}/thumbnail")
    public ResponseEntity<byte[]> thumbnail(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long place) throws IOException {
        long id=accounts.member(auth);
        var existing=db.queryForList("select p.thumbnail from places p where p.id=? and p.thumbnail is not null and "+SharedMap.VISIBLE,byte[].class,place,id,id,id,id);
        if(!existing.isEmpty()) return Photos.response(existing.getFirst());
        byte[] bytes=Photos.thumbnail(readPhoto(place,id));
        db.update("update places set thumbnail=? where id=? and thumbnail is null",bytes,place);
        return Photos.response(bytes);
    }
    @PostMapping("/places/{place}/share/{friend}") @Transactional
    public void share(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long place,@PathVariable long friend) {
        long id=accounts.member(auth);
        int count=db.update("""
            insert into deliveries(place_id,recipient)
            select p.id,? from places p join friendships f on f.low_id=? and f.high_id=? and f.accepted
            where p.id=? and p.owner_id=? on conflict do nothing
            """,friend,Math.min(id,friend),Math.max(id,friend),place,id);
        if(count==0) throw error(CONFLICT,"Проверьте, что место ваше, дружба подтверждена и точка ещё не отправлялась.");
        shared.changed();
    }
}
