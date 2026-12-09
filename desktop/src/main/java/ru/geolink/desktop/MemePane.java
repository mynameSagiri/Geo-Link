package ru.geolink.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import javax.sound.sampled.*;
import javafx.animation.*;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.layout.*;
import javafx.scene.Group;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.SVGPath;
import javafx.stage.*;
import javafx.util.Duration;
import static ru.geolink.desktop.Ui.*;

final class MemePane extends BorderPane implements AutoCloseable {
    private final Stage owner;
    private final Api api;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().factory());
    private final Timeline poll=new Timeline();
    private final MapPane map;
    private final StackPane field;
    private final VBox rail=column(12),card=column(8);
    private final Label subtitle=label("Загрузка…","muted"),status=label("","error"),progress=label("","muted");
    private final ToggleButton mute=new ToggleButton("🔊");
    private final TextArea caption=new TextArea();
    private final Label coordinates=label("Нажмите на карту","coords"),photoName=label("","muted"),soundName=label("","muted");
    private final Button submit=button("Сдать мем","primary",this::submit);
    private JsonNode home,room;
    private boolean closed,polling,sending;
    private int presentation;
    private String draftKey="",screen="";
    private double lat=Double.NaN,lon;
    private byte[] photo,sound;
    private Clip clip;
    private Button funny,nope;
    MemePane(Stage owner,Api api,Runnable copyright,boolean night){
        this.owner=owner;this.api=api;
        map=new MapPane(this::pick,copyright);map.setNight(night);map.focus(38,22,2);map.picking=false;
        card.setMaxSize(Region.USE_PREF_SIZE,Region.USE_PREF_SIZE);card.setAlignment(Pos.CENTER);
        card.getStyleClass().add("card");card.setMouseTransparent(true);card.setVisible(false);
        field=new StackPane(map,card);ThemeArt.clip(field,16);setCenter(field);
        var heading=column(3,label("Мемная карта","heading"),subtitle);heading.getStyleClass().add("map-heading");
        mute.getStyleClass().add("sight-toggle");mute.setAccessibleText("Выключить или включить звук");
        mute.setOnAction(e->{mute.setText(mute.isSelected()?"🔇":"🔊");if(mute.isSelected())stopSound();});
        HBox.setHgrow(heading,Priority.ALWAYS);heading.setMaxWidth(Double.MAX_VALUE);
        setTop(row(8,heading,mute));BorderPane.setMargin(getTop(),new Insets(0,0,10,0));
        rail.getStyleClass().add("game-panel");var panel=scroll(rail);panel.setMinWidth(225);panel.setPrefWidth(272);
        setRight(panel);BorderPane.setMargin(panel,new Insets(0,0,0,12));getStyleClass().add("workspace-body");setPadding(new Insets(14));
        status.managedProperty().bind(status.textProperty().isNotEmpty());status.visibleProperty().bind(status.managedProperty());setBottom(status);
        caption.setWrapText(true);caption.setPromptText("В чём шутка?");caption.setPrefRowCount(3);
        caption.textProperty().addListener((o,a,b)->checkDraft());
        poll.getKeyFrames().add(new KeyFrame(Duration.seconds(1),e->refresh()));poll.setCycleCount(Animation.INDEFINITE);poll.play();refresh();
    }
    // Vector reactions also render on Windows installations without color emoji fonts.
    private static Group reaction(boolean funny){
        var face=new Circle(12,12,11,Color.web(funny?"#ffcc49":"#b7d974"));
        var eyes=shape(funny?"M4 10 Q7 4 10 10 Q7 8 4 10 M14 10 Q17 4 20 10 Q17 8 14 10":
                "M3 8 L10 9 L9 11 L4 10 Z M14 9 L21 8 L20 10 L15 11 Z","#513744");
        var mouth=shape(funny?"M5 13 Q12 15 19 12 Q18 21 12 21 Q7 21 5 13 Z":
                "M6 17 Q6 12 12 12 Q19 12 19 17 Q14 20 6 17 Z","#623647");
        var detail=shape(funny?"M2 10 Q-2 14 1 15 Q4 16 4 13 Z M22 10 Q26 14 23 15 Q20 16 20 13 Z":
                "M8 15 Q12 16 16 15 L18 21 Q20 25 17 25 Q15 25 14 21 L14 24 Q12 27 11 23 L10 20 Q7 22 8 18 Z",funny?"#70c5fa":"#65a43d");
        return new Group(face,eyes,mouth,detail);
    }
    private static SVGPath shape(String path,String color){
        var s=new SVGPath();s.setContent(path);s.setFill(Color.web(color));return s;
    }
    void setNight(boolean night){map.setNight(night);}
    private void refresh(){
        if(closed||polling||sending)return;polling=true;
        worker.execute(()->{
            try{var next=api.get("/games");Platform.runLater(()->{polling=false;if(!closed)update(next);});}
            catch(Exception e){Platform.runLater(()->{polling=false;if(!closed)status.setText(e.getMessage());});}
        });
    }
    private void act(String path,Map<String,Object> payload){
        if(sending||closed)return;sending=true;rail.setDisable(true);status.setText("");
        worker.execute(()->{
            String failure=null;
            try{api.post(path,payload);}catch(Exception e){failure=e.getMessage();}
            String message=failure;
            Platform.runLater(()->{if(closed)return;sending=false;rail.setDisable(false);if(message!=null)status.setText(message);refresh();});
        });
    }
    private void move(String action,Map<String,Object> extra){
        var body=new HashMap<>(extra);body.put("game",room.path("game").asInt());body.put("round",room.path("round").asInt());
        act("/games/"+room.path("id").asLong()+"/"+action,body);
    }
    private void update(JsonNode next){
        if(next.equals(home))return;
        home=next;room=next.get("room");String phase=room==null?"home":room.path("phase").asText();
        String key=room==null?"home":room.path("id")+":"+room.path("game")+":"+room.path("round");
        if(!key.equals(draftKey)){draftKey=key;photo=null;sound=null;lat=Double.NaN;caption.clear();photoName.setText("");soundName.setText("");coordinates.setText("Нажмите на карту");}
        String shown=key+":"+phase+":"+(room==null?"":room.path("entry").path("id").asText());
        boolean changed=!shown.equals(screen);
        boolean keepReveal=phase.equals("reveal")&&screen.equals(shown.replace(":reveal:",":vote:"));
        if(changed&&!keepReveal){clearCard();map.clearMark();}
        screen=shown;map.picking=false;
        int n=0;if(room!=null)for(var p:room.path("players"))if(p.path("status").asText().equals("joined"))n++;
        switch(phase){
            case "home" -> {
                subtitle.setText("Три раунда мемов для своей компании");rail.getChildren().setAll(label("Игровая комната","section-title"),
                    label("Поставьте мем на карту и узнайте, кто рассмешит больше друзей.","body"),wide(button("Создать лобби","primary",()->act("/games",Map.of()))));
                for(var inv:home.path("invites")){
                    String path="/games/"+inv.path("id").asLong();
                    rail.getChildren().addAll(new Separator(),label("@"+inv.path("login").asText()+" приглашает в игру","subhead"),
                        row(6,button("Войти","primary",()->act(path+"/join",Map.of())),button("Отклонить","quiet",()->act(path+"/decline",Map.of()))));
                }
            }
            case "lobby" -> {
                subtitle.setText("Лобби · участников: "+n);rail.getChildren().setAll(label("Состав лобби","section-title"));
                for(var p:room.path("players"))rail.getChildren().add(label("@"+p.path("login").asText()+(p.path("status").asText().equals("invited")?" · приглашён":""),"body"));
                if(room.path("leader").asBoolean()){
                    var start=wide(button("Начать игру","primary",()->move("start",Map.of())));start.setDisable(n<2);rail.getChildren().add(start);
                    rail.getChildren().add(label("Пригласить друзей","subhead"));
                    for(var f:room.path("friends"))rail.getChildren().add(wide(button("@"+f.path("login").asText(),"quiet",()->move("invite",Map.of("player",f.path("id").asLong())))));
                    if(room.path("friends").isEmpty())rail.getChildren().add(label("Для старта нужны хотя бы два участника. Друзей можно добавить во вкладке «Друзья».","muted"));
                }else rail.getChildren().add(label("Лидер начнёт матч, когда все соберутся.","muted"));
                leaveButton(false);
            }
            case "draft" -> {
                subtitle.setText("Раунд "+room.path("round").asInt()+" из 3 · подготовка мемов");
                map.picking=!room.path("submitted").asBoolean();
                progress.setText("Готовы "+room.path("ready").asInt()+" из "+n);
                if(!map.picking){
                    clearCard();rail.getChildren().setAll(label("Мем принят","section-title"),progress,label("Ждём остальные точки.","muted"));leaveButton(true);
                }else if(changed){
                    rail.getChildren().setAll(label("Твой мем","section-title"),coordinates,caption,wide(button("Картинка или GIF","quiet",()->choose(false))),photoName,
                        wide(button("Звук · до 5 секунд","quiet",()->choose(true))),soundName,button("Предпросмотр","quiet",this::preview),wide(submit),progress);
                    leaveButton(true);checkDraft();
                }
            }
            case "vote","reveal" -> {
                var entry=room.path("entry");boolean reveal=phase.equals("reveal"),mine=entry.path("mine").asBoolean();
                subtitle.setText("Раунд "+room.path("round").asInt()+" из 3 · показ мемов");
                if(changed){
                    rail.getChildren().setAll(label(reveal?"Мем от @"+entry.path("author").asText():"Чья это точка?","section-title"),progress);
                    if(!reveal&&!mine){
                        long id=entry.path("id").asLong();
                        funny=wide(button("Смешно","primary",()->move("vote",Map.of("entry",id,"funny",true))));
                        nope=wide(button("Не смешно","quiet",()->move("vote",Map.of("entry",id,"funny",false))));
                        funny.setGraphic(reaction(true));nope.setGraphic(reaction(false));
                        rail.getChildren().addAll(funny,nope);
                    }else if(mine&&!reveal)rail.getChildren().add(label("Это твой мем. Голосуют друзья.","muted"));
                    leaveButton(true);
                    if(!keepReveal)present(entry);
                }
                if(reveal)progress.setText("Смешно: "+room.path("funny").asInt()+"   ·   Не смешно: "+(room.path("votes").asInt()-room.path("funny").asInt()));
                else{
                    progress.setText("Проголосовали "+room.path("votes").asInt()+" из "+(n-1));
                    if(!mine){boolean lock=room.path("voted").asBoolean()||!card.isVisible();funny.setDisable(lock);nope.setDisable(lock);}
                }
            }
            case "tie" -> {
                subtitle.setText("Ничья · решающий голос");rail.getChildren().setAll(label("Лучшие мемы финалистов","section-title"),
                    label("Посмотри мемы и выбери один чужой. Голоса финала решают только ничью.","muted"));
                for(var e:room.path("choices")){
                    rail.getChildren().add(button("▶  @"+e.path("login").asText(),"quiet",()->present(e)));
                    if(!room.path("voted").asBoolean()&&e.path("player").asLong()!=room.path("me").asLong())
                        rail.getChildren().add(button("Голос за @"+e.path("login").asText(),"primary",()->move("final-vote",Map.of("entry",e.path("id").asLong()))));
                }
                rail.getChildren().add(label("Голосов: "+room.path("votes").asInt()+" из "+n,"muted"));leaveButton(true);
            }
            case "result" -> {
                subtitle.setText("Три раунда завершены");rail.getChildren().setAll(label("Таблица мест","section-title"));
                int position=0,rank=0,last=-1,lastBonus=-1;
                for(var p:room.path("board")){
                    position++;int likes=p.path("funny").asInt(),bonus=p.path("bonus").asInt();if(likes!=last||bonus!=lastBonus)rank=position;
                    var score=column(3,label(rank+".  @"+p.path("login").asText(),"subhead"),
                        label("Смешно: "+likes+"   ·   Не смешно: "+p.path("nope").asInt()+(bonus>0?"   ·   Финал: "+bonus:""),"muted"));
                    score.getStyleClass().add(rank==1?"map-heading":"card");rail.getChildren().add(score);
                    last=likes;lastBonus=bonus;
                }
                var best=room.path("best");rail.getChildren().addAll(new Separator(),label("Мем вечера","subhead"),label("@"+best.path("login").asText()+" · Смешно: "+best.path("funny").asInt(),"muted"),
                    wide(button("▶  Повторить мем","quiet",()->present(best))));
                if(room.path("leader").asBoolean()&&n>=2)rail.getChildren().add(wide(button("Реванш","primary",()->move("rematch",Map.of()))));
                leaveButton(false);
            }
        }
    }
    private void leaveButton(boolean endsMatch){
        rail.getChildren().add(button("Выйти из комнаты","link",()->{
            if(!endsMatch||ProfilePane.confirm(owner,"Завершить этот матч?","Выход во время игры закрывает комнату для всей компании. Чтобы вернуться позже, просто откройте другую вкладку.","Завершить"))
                move("leave",Map.of());
        }));
    }
    private void pick(double a,double o){lat=a;lon=o;coordinates.setText(String.format(Locale.ROOT,"%.3f, %.3f",a,o));clearCard();checkDraft();}
    private void checkDraft(){submit.setDisable(!Double.isFinite(lat)||photo==null||caption.getText().isBlank()||caption.getText().length()>360);}
    private void choose(boolean audio){
        var picker=new FileChooser();picker.setTitle(audio?"Короткий звук":"Картинка мема");
        picker.getExtensionFilters().add(audio?new FileChooser.ExtensionFilter("WAV","*.wav"):new FileChooser.ExtensionFilter("JPEG, PNG, GIF","*.jpg","*.jpeg","*.png","*.gif"));
        File file=picker.showOpenDialog(owner);if(file!=null)attach(file,audio);
    }
    void attach(File file,boolean audio){
        try{
            if(audio){
                if(Files.size(file.toPath())>2_000_000)throw new IOException("Выберите PCM WAV до 5 секунд.");
                var bytes=Files.readAllBytes(file.toPath());var f=AudioSystem.getAudioFileFormat(new ByteArrayInputStream(bytes));var a=f.getFormat();
                if(!AudioFileFormat.Type.WAVE.equals(f.getType())||f.getFrameLength()<=0||f.getFrameLength()>5*a.getFrameRate()||
                   !(a.getEncoding().equals(AudioFormat.Encoding.PCM_SIGNED)||a.getEncoding().equals(AudioFormat.Encoding.PCM_UNSIGNED))||
                   a.getChannels()>2||a.getSampleRate()<8000||a.getSampleRate()>48000||(a.getSampleSizeInBits()!=8&&a.getSampleSizeInBits()!=16))
                    throw new IOException("Выберите PCM WAV до 5 секунд, 8 или 16 бит, 8–48 кГц.");
                sound=bytes;soundName.setText(file.getName());
                soundName.setOnMouseClicked(e->{sound=null;soundName.setText("");});soundName.setTooltip(new Tooltip("Нажмите, чтобы убрать звук"));
            }else{photo=PhotoFiles.readMany(List.of(file)).getFirst();photoName.setText(file.getName());}
            status.setText("");checkDraft();
        }catch(Exception ex){status.setText("Не удалось выбрать файл. "+ex.getMessage());}
    }
    private void submit(){
        var data=new HashMap<String,Object>();data.put("lat",lat);data.put("lon",lon);data.put("image",photo);data.put("sound",sound);data.put("caption",caption.getText());
        move("submit",data);
    }
    private void preview(){
        if(photo==null||!Double.isFinite(lat)){status.setText("Сначала выберите точку и картинку.");return;}
        clearCard();int seq=presentation;map.flyTo(lat,lon,()->{if(seq==presentation)display(photo,sound,caption.getText());});
    }
    private void present(JsonNode e){
        clearCard();int seq=presentation;long roomId=room.path("id").asLong();
        map.setMouseTransparent(true);
        var landed=new CompletableFuture<Void>();
        map.flyTo(e.path("lat").asDouble(),e.path("lon").asDouble(),()->landed.complete(null));
        fetchMedia(roomId,e,seq,landed);
    }
    private void fetchMedia(long roomId,JsonNode entry,int seq,CompletableFuture<Void> landed){
        worker.execute(()->{
            try{
                var data=api.get("/games/"+roomId+"/media/"+entry.path("id").asLong());
                byte[] img=data.get("image").binaryValue();byte[] wav=data.path("sound").isNull()?null:data.get("sound").binaryValue();
                landed.thenRunAsync(()->{if(!closed&&seq==presentation){
                    display(img,wav,entry.path("caption").asText());
                    if(room.path("phase").asText().equals("vote")&&!entry.path("mine").asBoolean()&&!room.path("voted").asBoolean()){funny.setDisable(false);nope.setDisable(false);}
                }},Platform::runLater);
            }catch(Exception ex){Platform.runLater(()->{if(!closed&&seq==presentation){
                map.setMouseTransparent(false);status.setText("Не удалось загрузить мем. "+ex.getMessage());
                rail.getChildren().add(button("Повторить загрузку","quiet",()->present(entry)));
            }});}
        });
    }
    private void display(byte[] img,byte[] wav,String text){
        var picture=new ImageView(new Image(new ByteArrayInputStream(img),780,520,true,true));picture.setPreserveRatio(true);
        picture.fitWidthProperty().bind(field.widthProperty().multiply(.73));picture.fitHeightProperty().bind(field.heightProperty().multiply(.50));
        var line=label(text,"subhead");line.setMaxWidth(Math.max(120,field.getWidth()*.7));
        card.getChildren().setAll(picture,line);card.setVisible(true);Motion.reveal(card,0,9);map.setMouseTransparent(false);
        if(wav!=null&&!mute.isSelected())try{stopSound();clip=AudioSystem.getClip();try(var input=AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav))){clip.open(input);}clip.start();}
        catch(Exception ex){stopSound();status.setText("Не удалось воспроизвести звук на этом устройстве.");}
    }
    private void stopSound(){if(clip!=null){clip.stop();clip.close();clip=null;}}
    private void clearCard(){presentation++;stopSound();card.getChildren().clear();card.setVisible(false);map.setMouseTransparent(false);}
    public void close(){closed=true;poll.stop();clearCard();map.close();worker.shutdownNow();}
}
