package ru.geolink.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.layout.*;
import javafx.stage.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static ru.geolink.desktop.Ui.*;

final class Workspace {
    private enum Page {
        MAP("Карта"), GAME("Мемная карта"), MINE("Мои места"), INBOX("Полученные"), FRIENDS("Друзья"), PROFILE("Профиль");
        final String title;
        Page(String title){this.title=title;}
    }
    final BorderPane root = new BorderPane();
    final HBox brand = Motion.brand();
    private final Stage stage;
    private final Appearance appearance = new Appearance();
    private final Button themeSwitch;
    private final Api api = new Api();
    private final RememberedSession remembered = new RememberedSession(api.endpoint());
    private final javafx.animation.PauseTransition retryLogin = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(15));
    private int loginVersion;
    private record RestoredLogin(String token, String login) {}
    private final ExecutorService worker=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().factory());
    private final VBox side=new VBox(8), info=new VBox(13);
    private final BorderPane content=new BorderPane();
    private final MapPane map;
    private final Runnable copyright;
    private MemePane game;
    private Node inspectorPanel,searchBar;
    private ProfilePane profile;
    private final Label requestCount=label("","request-count");
    private final Set<Long> dismissedRequests=new HashSet<>();
    private JsonNode friendRows;
    private VBox friendList;
    private long shownRequest;
    private final Label gameBadge=label("","request-count");
    private final javafx.animation.Timeline invitations=new javafx.animation.Timeline();
    private boolean checkingInvitations;
    private Landmarks.Site site;
    private final MapFeed feed=new MapFeed();
    private final Label mapStatus=label("","muted");
    private VBox thread;
    private long lastBubble;
    private int historyRequest;
    private PhotoDeck placeDeck;
    private VBox gallerySlot;
    private PhotoCarousel carousel;
    private final TextField search=new TextField();
    private final Label notice=label("","status");
    private final Map<Page,Button> nav=new EnumMap<>(Page.class);
    private final TextField title=new TextField();
    private final TextArea description=new TextArea();
    private final ContextMenu matches=new ContextMenu();
    private final AddressSearch addresses=new AddressSearch();
    private final ExecutorService searchWorker=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().factory());
    private Future<?> pendingSearch;
    private int searchVersion;
    private Page page=Page.MAP;
    private String user="";
    private Double lat,lon;
    private final List<byte[]> draftPhotos=new ArrayList<>();
    private int draftIndex;
    private JsonNode selected;
    private long pendingSavedPlace;
    private List<JsonNode> saved=List.of();
    private int generation;
    private boolean busy;
    private Dialog<Void> loginDialog;

    Workspace(Stage stage,Runnable copyright) {
        this.stage=stage;this.copyright=copyright;
        map=new MapPane(this::picked,copyright,p->selectPlace(p,false),this::enlarge,feed::thumbnail,feed::detail,this::landmark);
        map.places.frameChanged=(id,index)->{
            if(selected!=null&&selected.path("id").asLong()==id&&placeDeck!=null)placeDeck.select(index);
        };
        themeSwitch = appearance.switchButton(this::changeTheme);
        root.sceneProperty().addListener((o, old, scene) -> {
            if (scene != null) Appearance.apply(scene.getRoot(), appearance.night());
        });
        matches.setOnShowing(e -> Appearance.apply(matches.getScene().getRoot(), appearance.night()));
        map.setNight(appearance.night());
        content.centerProperty().addListener((o,old,next)->Motion.reveal(next,0,9));
        root.getStyleClass().add("shell");
        side.getStyleClass().add("sidebar"); side.setPrefWidth(204); side.setMinWidth(170);
        info.getStyleClass().add("details");
        var inspector=scroll(info); inspector.getStyleClass().add("inspector"); inspector.setPrefWidth(280); inspector.setMinWidth(242);
        content.getStyleClass().add("workspace-body");
        root.setLeft(side); root.setRight(inspector); root.setCenter(content);
        search.setPromptText("Страна, город, улица, дом или координаты");search.setId("search");
        search.textProperty().addListener((o,old,value)->matches.hide());
        matches.setOnHidden(e->{searchVersion++;if(pendingSearch!=null)pendingSearch.cancel(true);});
        search.setOnAction(e->find()); HBox.setHgrow(search,Priority.ALWAYS);
        Button find=button("Найти","quiet",this::find);
        var bar=row(8,search,find); bar.getStyleClass().add("toolbar");
        content.setTop(bar);searchBar=bar;inspectorPanel=inspector;
        var footer=row(8,notice);footer.getStyleClass().add("footer");content.setBottom(footer);
        footer.visibleProperty().bind(notice.textProperty().isNotEmpty());footer.managedProperty().bind(footer.visibleProperty());
        title.setId("place-title"); title.setPromptText("Название места");
        description.setId("description"); description.setPromptText("Что здесь стоит увидеть?"); description.setPrefRowCount(3); description.setWrapText(true);
        invitations.getKeyFrames().add(new javafx.animation.KeyFrame(javafx.util.Duration.seconds(9),e->checkGameInvites()));
        invitations.setCycleCount(javafx.animation.Animation.INDEFINITE);
        sidebar(); showMap(); emptyDetails();
        retryLogin.setOnFinished(e -> restoreLogin());
        restoreLogin();
    }
    private void changeTheme(boolean dark) {
        var sceneRoot = root.getScene().getRoot();
        Runnable apply = () -> {
            Appearance.apply(sceneRoot, dark);
            map.setNight(dark);
            if(game!=null)game.setNight(dark);
        };
        if (sceneRoot instanceof WindowFrame frame) frame.revealTheme(themeSwitch, apply);
        else apply.run();
    }
    void close() {invitations.stop();if(game!=null)game.close();loginVersion++;retryLogin.stop();matches.hide();searchWorker.shutdownNow();feed.close();map.places.stopFlight();map.close(); worker.shutdownNow();}
    private void checkGameInvites(){
        if(user.isEmpty()||checkingInvitations)return;
        if(game!=null){gameBadge.setText("");gameBadge.setVisible(false);return;}
        String token=api.token;checkingInvitations=true;
        fetch(()->api.get("/games"),data->{checkingInvitations=false;if(!token.equals(api.token))return;
            int count=data.path("invites").size();gameBadge.setText(count>0?String.valueOf(count):"");gameBadge.setVisible(count>0);
        },err->checkingInvitations=false);
    }
    private void sidebar() {
        side.getChildren().clear();
        brand.setMaxWidth(Region.USE_PREF_SIZE);
        VBox.setMargin(brand,new Insets(0,0,2,4));
        var portrait=ThemeArt.portrait(root, appearance);
        side.getChildren().addAll(brand,portrait);
        side.getChildren().add(label("НАВИГАЦИЯ","eyebrow"));
        for(Page p:Page.values()) {
            var b=wide(button(p.title,"nav",()->navigate(p)));
            b.setGraphic(ThemeArt.navIcon(p.name())); b.setGraphicTextGap(10); b.setAlignment(Pos.CENTER_LEFT);
            nav.put(p,b);
            if(p==Page.FRIENDS){
                requestCount.setId("friend-request-count");requestCount.setMouseTransparent(true);
                requestCount.setVisible(friendRows!=null && !requestCount.getText().isEmpty());
                var entry=new StackPane(b,requestCount);
                StackPane.setAlignment(requestCount,Pos.CENTER_RIGHT);StackPane.setMargin(requestCount,new Insets(0,10,0,0));
                side.getChildren().add(entry);
            }else if(p==Page.GAME){
                gameBadge.setMouseTransparent(true);gameBadge.setVisible(!user.isEmpty()&&!gameBadge.getText().isEmpty());
                var entry=new StackPane(b,gameBadge);StackPane.setAlignment(gameBadge,Pos.CENTER_RIGHT);
                StackPane.setMargin(gameBadge,new Insets(0,8,0,0));side.getChildren().add(entry);
            }else side.getChildren().add(b);
        }
        var accountBar = row(6, label(user.isEmpty()?"ГОСТЕВОЙ РЕЖИМ":"АККАУНТ","eyebrow"), spring(), themeSwitch);
        side.getChildren().addAll(spring(),new Separator(),accountBar);
        if(!user.isEmpty()) side.getChildren().add(label("@"+user,"subhead"));
        side.getChildren().add(wide(button(user.isEmpty()?"Войти в аккаунт":"Выйти","quiet",()->{
            if(user.isEmpty()) auth(()->navigate(page));
            else signOut();
        })));
        highlight();
    }
    private void highlight() {
        nav.forEach((p,b)->{ b.getStyleClass().remove("current"); if(p==page)b.getStyleClass().add("current"); });
    }
    private void navigate(Page target) {
        if(game!=null){game.close();game=null;root.setRight(inspectorPanel);content.setTop(searchBar);}
        pendingSavedPlace=0;
        profile=null;map.places.stopFlight();thread=null;page=target; generation++; highlight(); matches.hide(); notice.setText("");
        if(target==Page.MAP) { showMap(); if(selected!=null) view(selected); else if(site!=null)landmark(site);else if(lat!=null) draft(); else emptyDetails(); return; }
        emptyDetails();
        if(user.isEmpty()) {
            content.setCenter(message(target.title,"Войдите, чтобы открыть этот раздел.",button("Войти","primary",()->auth(()->navigate(target))))); return;
        }
        if(target==Page.GAME){
            root.setRight(null);content.setTop(null);
            game=new MemePane(stage,api,copyright,appearance.night());content.setCenter(game);
        }else if(target==Page.PROFILE)openProfile(0,true);else listPage(target);
    }
    private void showMap() {
        var heading=column(3,row(10,label("Карта","heading"),spring(),mapStatus),label("Щёлкните по карте, чтобы выбрать место","muted"));
        heading.getStyleClass().add("map-heading");
        var body=new BorderPane(map);body.getStyleClass().add("map-page");body.setTop(heading);
        BorderPane.setMargin(heading,new Insets(0,0,10,0));
        ThemeArt.clip(map,18);content.setCenter(body);
        notice.setText("");
    }
    private VBox message(String heading,String text,Node... actions) {
        var box=column(12,label(heading,"heading"),label(text,"muted")); box.getStyleClass().add("page");
        box.getChildren().addAll(actions); return box;
    }
    private void emptyDetails() {
        Motion.reveal(info,7,0);
        info.getChildren().setAll(label("КАРТОЧКА МЕСТА","eyebrow"),label("Выбранная точка","section-title"),new Separator(),
                ThemeArt.emptyPlace(),label("Выберите место","subhead"),
                label("Щёлкните по карте или откройте сохранённую точку, чтобы увидеть её здесь.","muted"));
    }
    private void picked(double a,double o) {
        if(busy) return;
        pendingSavedPlace=0;
        site=null;map.places.stopFlight();thread=null;placeDeck=null;carousel=null;selected=null; lat=a; lon=o; draft(); notice.setText("Точка выбрана");
    }
    private String coords(double a,double o) { return String.format(Locale.ROOT,"%.5f,  %.5f",a,o); }
    private void reset() { pendingSavedPlace=0;site=null;map.places.stopFlight();thread=null;placeDeck=null;carousel=null;selected=null;lat=null;lon=null;draftPhotos.clear();draftIndex=0;title.clear();description.clear();map.clearMark(); }
    private void landmark(Landmarks.Site chosen){
        reset();site=chosen;map.mark(chosen.lat(),chosen.lon());
        Motion.reveal(info,7,0);
        info.getChildren().setAll(label("ДОСТОПРИМЕЧАТЕЛЬНОСТЬ","eyebrow"),label(chosen.name(),"section-title"),
                label(chosen.city()+"  ·  "+chosen.kind(),"subhead"),label(coords(chosen.lat(),chosen.lon()),"coords"),
                button("Приблизить на карте","quiet",()->map.focusSite(chosen)));
        notice.setText("Объект из встроенного каталога");
    }
    private void openProfile(long id,boolean own){
        int version=++generation;page=Page.PROFILE;highlight();matches.hide();thread=null;map.places.stopFlight();
        emptyDetails();notice.setText("");
        profile=new ProfilePane(stage,api,worker,()->version==generation,this::openPlace,id,own);
        content.setCenter(scroll(profile));
        info.getChildren().setAll(label("ПРОФИЛЬ","eyebrow"),label(own?"Мой профиль":"Профиль друга","section-title"),
                button("К списку друзей","quiet",()->navigate(Page.FRIENDS)));
    }
    private void draft() {
        Motion.reveal(info,7,0);
        info.getChildren().setAll(label("КАРТОЧКА МЕСТА","eyebrow"),label("Новое место","section-title"),
                label(coords(lat,lon),"coords"),new Separator(),label("Название","field-label"),title,
                label("Описание","field-label"),description,label("Фотография","field-label"));
        if(!draftPhotos.isEmpty()){
            var deck=PhotoDeck.local(draftPhotos,draftIndex);
            deck.position.addListener((o,old,now)->draftIndex=now.index());
            info.getChildren().add(new PhotoCarousel(stage,deck,false));
            info.getChildren().add(button("Убрать этот кадр","link",()->{
                draftPhotos.remove(draftIndex);
                draftIndex=Math.max(0,Math.min(draftIndex,draftPhotos.size()-1));draft();
            }));
        }
        info.getChildren().add(wide(button("＋  Добавить фото","quiet",()->choosePhotos(null))));
        var save=wide(button("Сохранить место","primary",this::save)); save.setId("save");
        info.getChildren().addAll(label("После сохранения точку и фото увидят ваши друзья.","muted"),save);
    }
    private void choosePhotos(Long existing){
        var files=PhotoFiles.selectMany(stage);if(files.isEmpty())return;
        if(existing==null && files.size()+draftPhotos.size()>8){report("При создании можно выбрать 8 фото. Остальные добавьте в сохранённую точку.");return;}
        if(existing==null){
            task(()->PhotoFiles.readMany(files),images->{draftIndex=draftPhotos.size();draftPhotos.addAll(images);draft();});
        }else{
            report("Загрузка фотографий…");
            task(()->api.post("/places/"+existing+"/gallery",Map.of("photos",PhotoFiles.readMany(files))),done->report("Фотографии добавлены"));
        }
    }
    private void save() {
        if(title.getText().isBlank()) {report("Введите название места.");title.requestFocus();return;}
        if(user.isEmpty()) {auth(this::save);return;}
        var body=new LinkedHashMap<String,Object>();
        body.put("title",title.getText());body.put("description",description.getText());body.put("lat",lat);body.put("lon",lon);body.put("photos",List.copyOf(draftPhotos));
        body.put("published",true);
        task(()->api.post("/places",body),r->{
            double a=lat, o=lon;
            reset();
            map.moved=true;
            map.mark(a,o);
            emptyDetails();
            pendingSavedPlace=r.path("id").asLong();
            showSavedPlaceIfReady();
            notice.setText("Место сохранено");
        });
    }
    private void showSavedPlaceIfReady() {
        if(page!=Page.MAP || pendingSavedPlace==0)return;
        var place=map.places.place(pendingSavedPlace);
        if(place!=null){pendingSavedPlace=0;view(place);}
    }
    private void listPage(Page target) {
        int version=generation;
        var body=column(12); body.getStyleClass().add("page");
        body.getChildren().add(row(8,label(target.title,"heading"),spring(),button("Обновить","quiet",()->navigate(target))));
        if(target==Page.FRIENDS) {
            var login=new TextField();login.setPromptText("Логин друга");HBox.setHgrow(login,Priority.ALWAYS);
            var add=button("Пригласить","primary",()->{
                String friendLogin=login.getText().strip();
                task(()->api.post("/friends",Map.of("login",friendLogin)),r->navigate(Page.FRIENDS));
            });
            body.getChildren().add(row(6,login,add));
        }
        var items=column(8,label("Загрузка…","muted"));body.getChildren().add(items);content.setCenter(scroll(body));
        if(target==Page.FRIENDS){
            friendList=items;
            if(friendRows!=null)renderFriends();
            var atOpen=friendRows;
            fetch(()->api.get("/friends"),rows->{
                if(version==generation && friendRows==atOpen)updateFriends(rows);
            },err->{if(version==generation && friendRows==null)items.getChildren().setAll(label(err,"error"));});
            return;
        }
        String path=target==Page.MINE?"/places":"/inbox";
        fetch(()->api.get(path),rows->{
            if(version!=generation) return;
            items.getChildren().clear();
            if(target==Page.MINE) {var list=new ArrayList<JsonNode>();rows.forEach(list::add);saved=List.copyOf(list);}
            for(var item:rows) {
                var open=wide(button(item.path("title").asText(),"place-item",()->openPlace(item)));
                open.setAlignment(Pos.CENTER_LEFT);
                var cell=column(4,open,label(target==Page.INBOX?"От @"+item.path("owner").asText():coords(item.path("lat").asDouble(),item.path("lon").asDouble()),"muted"));
                cell.getStyleClass().add("card");items.getChildren().add(cell);
            }
            Motion.reveal(items,0,6);
            if(rows.isEmpty()) items.getChildren().add(label(switch(target){
                case MINE -> "Здесь появятся места, которые вы сохраните на карте.";
                case INBOX -> "Здесь появятся точки, которыми с вами поделятся друзья.";
                default -> "Пригласите друга по логину. Входящие заявки появятся здесь."; },"muted"));
        },err->{if(version==generation)items.getChildren().setAll(label(err,"error"));});
    }
    private void updateFriends(JsonNode rows){
        boolean changed=!rows.equals(friendRows);
        friendRows=rows;
        if(changed){displayRequests();if(page==Page.FRIENDS && friendList!=null)renderFriends();}
    }
    private void renderFriends(){
        friendList.getChildren().clear();
        for(var f:friendRows)friendRow(friendList,f);
        if(friendRows.isEmpty())friendList.getChildren().add(label("Пригласите друга по логину. Входящие заявки появятся здесь.","muted"));
    }
    private void displayRequests(){
        var pending=new LinkedHashMap<Long,String>();
        if(friendRows!=null)for(var f:friendRows)if("incoming".equals(f.path("status").asText()))
            pending.put(f.path("id").asLong(),f.path("login").asText());
        dismissedRequests.retainAll(pending.keySet());
        requestCount.setText(pending.isEmpty()?"":String.valueOf(pending.size()));requestCount.setVisible(!pending.isEmpty());
        var next=pending.keySet().stream().filter(id->!dismissedRequests.contains(id)).findFirst();
        if(next.isEmpty()){shownRequest=0;root.setTop(null);return;}
        long id=next.get();
        if(id==shownRequest)return;
        shownRequest=id;
        var accept=wide(button("@"+pending.get(id)+" хочет добавить вас в друзья   ·   Принять","request-action",()->acceptRequest(id)));
        accept.setId("accept-friend-notice");accept.setAlignment(Pos.CENTER_LEFT);HBox.setHgrow(accept,Priority.ALWAYS);
        var dismiss=button("×","request-close",()->{dismissedRequests.add(id);displayRequests();});
        dismiss.setAccessibleText("Скрыть уведомление");
        var banner=row(8,accept,dismiss);banner.getStyleClass().add("request-banner");
        root.setTop(banner);Motion.reveal(banner,0,-5);
    }
    private void acceptRequest(long id){
        task(()->{api.post("/friends/"+id+"/accept",Map.of());return api.get("/friends");},this::updateFriends);
    }
    private void friendRow(VBox items,JsonNode f) {
        String status=f.path("status").asText();
        var line=row(7,label("@"+f.path("login").asText(),"subhead"),spring());
        if(status.equals("friend"))line.getChildren().add(button("Профиль","quiet",()->openProfile(f.path("id").asLong(),false)));
        if(status.equals("incoming")) line.getChildren().add(button("Принять","primary",()->acceptRequest(f.path("id").asLong())));
        else line.getChildren().add(label(status.equals("friend")?"В друзьях":"Заявка отправлена","muted"));
        line.getStyleClass().add("card");items.getChildren().add(line);
    }
    private void openPlace(JsonNode p) {
        selectPlace(p,true);
    }
    private void selectPlace(JsonNode p,boolean center) {
        profile=null;reset();page=Page.MAP;generation++;highlight();
        if(center)showMap();
        double a=p.path("lat").asDouble(),o=p.path("lon").asDouble();
        map.moved=true;if(center)map.focus(a,o,14);
        map.mark(a,o);view(p);
    }
    private void enlarge(JsonNode place) {
        if(carousel!=null)carousel.openFull();
    }
    private void snapshot(JsonNode update) {
        if(update.has("friends"))updateFriends(update.get("friends"));
        var rows=update.path("places");
        var removed=new HashSet<Long>();
        for(long id:map.places.ids())removed.add(id);
        var mine=new ArrayList<JsonNode>();
        for(var p:rows){removed.remove(p.path("id").asLong());if(p.path("owner").asText().equals(user))mine.add(p);}
        saved=List.copyOf(mine);map.updatePlaces(rows);
        showSavedPlaceIfReady();
        if(profile!=null)profile.updatePlaces(rows);
        if(selected!=null&&removed.contains(selected.path("id").asLong())){
            reset();if(page==Page.MAP){emptyDetails();notice.setText("Автор удалил точку");}
        }
        if(!removed.isEmpty()&&(page==Page.MINE||page==Page.INBOX)){navigate(page);return;}
        if(page!=Page.MAP||selected==null||thread==null)return;
        var latest=map.places.place(selected.path("id").asLong());
        if(latest!=null){
            boolean changed=!FrameRef.list(selected).equals(FrameRef.list(latest));
            selected=latest;if(changed)refreshGallery(latest);
            if(burst(latest))loadHistory(latest.path("id").asLong());
        }
    }
    private boolean burst(JsonNode place) {
        var fresh=new ArrayList<JsonNode>();long previous=lastBubble;
        for(var message:place.path("comments")){
            long id=message.path("id").asLong();
            if(id>previous){fresh.add(message);lastBubble=Math.max(lastBubble,id);}
        }
        map.places.fly(place.path("id").asLong(),fresh);
        return !fresh.isEmpty();
    }
    private void loadHistory(long id) {
        int request=++historyRequest;
        var box=thread;
        fetch(()->api.get("/places/"+id+"/comments"),rows->{
            if(thread!=box||historyRequest!=request)return;
            box.getChildren().clear();
            for(var message:rows){
                var item=column(2,label("@"+message.path("author").asText(),"bubble-author"),label(message.path("body").asText(),"body"));
                box.getChildren().add(item);
            }
            if(rows.isEmpty())box.getChildren().add(label("Здесь можно оставить первое сообщение.","muted"));
        },err->{if(thread==box&&historyRequest==request)box.getChildren().setAll(label(err,"error"));});
    }
    private void discussion(long id) {
        thread=column(9,label("Загрузка…","muted"));
        var editor=new TextField();editor.setId("comment-input");editor.setPromptText("Сообщение к точке");
        var send=wide(button("Отправить сообщение","primary",()->{}));send.setId("send-comment");
        send.setOnAction(e->{
            String body=editor.getText().strip();
            if(body.isEmpty()||body.length()>300){report("Введите от 1 до 300 символов.");return;}
            editor.setDisable(true);send.setDisable(true);
            fetch(()->api.post("/places/"+id+"/comments",Map.of("body",body)),r->{
                editor.clear();editor.setDisable(false);send.setDisable(false);
                if(selected!=null&&selected.path("id").asLong()==id&&thread!=null)loadHistory(id);
            },err->{editor.setDisable(false);send.setDisable(false);report(err);});
        });
        editor.setOnAction(e->send.fire());
        info.getChildren().addAll(new Separator(),label("Сообщения","subhead"),editor,send,thread);loadHistory(id);
    }
    private void view(JsonNode p) {
        long id=p.path("id").asLong();
        var cached=map.places.place(id);
        selected=cached==null?p:cached;lastBubble=0;map.places.stopFlight();burst(selected);
        placeDeck=null;carousel=null;
        Motion.reveal(info,7,0);
        info.getChildren().setAll(label("КАРТОЧКА МЕСТА","eyebrow"),label(p.path("title").asText(),"section-title"),
            label(coords(p.path("lat").asDouble(),p.path("lon").asDouble()),"coords"),new Separator(),
            label("Сохранил @"+p.path("owner").asText(),"muted"),label(p.path("description").asText(),"body"));
        gallerySlot=column(4);info.getChildren().add(gallerySlot);refreshGallery(selected);
        if(p.path("owner").asText().equals(user)) {
            info.getChildren().add(wide(button("＋  Добавить фото","quiet",()->choosePhotos(id))));
            if(!selected.path("published").asBoolean())info.getChildren().add(wide(button("Показать всем друзьям","quiet",()->
                task(()->api.post("/places/"+id+"/publish",Map.of()),r->{notice.setText("Точка доступна друзьям");navigate(Page.MINE);}))));
            info.getChildren().addAll(wide(button("Отправить другу","quiet",()->share(id))),
                    wide(button("Удалить точку","danger",()->deletePlace(id,p.path("title").asText()))));
        }
        if(p.path("owner_id").asLong()>0)info.getChildren().add(button("Профиль автора","link",()->
                openProfile(p.path("owner_id").asLong(),p.path("owner").asText().equals(user))));
        discussion(id);
    }
    private void refreshGallery(JsonNode place){
        var frames=FrameRef.list(place);if(frames.isEmpty())return;
        var sources=PhotoDeck.remote(frames,api);long id=place.path("id").asLong();
        if(placeDeck!=null){placeDeck.appendSnapshot(sources);return;}
        placeDeck=new PhotoDeck(sources,map.places.frameIndex(id));
        placeDeck.position.addListener((o,old,value)->map.places.selectFrame(id,value.index()));
        carousel=new PhotoCarousel(stage,placeDeck,false);gallerySlot.getChildren().setAll(carousel);
    }
    private void deletePlace(long id,String name){
        if(!ProfilePane.confirm(stage,"Удалить «"+name+"»?","Точка, её фото и сообщения исчезнут у вас и у друзей.","Удалить"))return;
        task(()->api.delete("/places/"+id),r->{reset();emptyDetails();notice.setText("Точка удалена");});
    }
    private void share(long place) {
        task(()->api.get("/friends"),rows->{
            var recipients=new LinkedHashMap<String,Long>();
            rows.forEach(f->{if(f.path("status").asText().equals("friend"))recipients.put(f.path("login").asText(),f.path("id").asLong());});
            if(recipients.isEmpty()) {report("Для отправки добавьте друга и дождитесь подтверждения заявки.");return;}
            var dialog=AppDialog.<ButtonType>create(stage,"Отправить точку",AppDialog.Icon.SEND,400);
            var names=new ComboBox<String>();names.getItems().setAll(recipients.keySet());
            names.getSelectionModel().selectFirst();names.setMaxWidth(Double.MAX_VALUE);
            var field=label("Кому отправить","field-label");field.setLabelFor(names);
            dialog.getDialogPane().setContent(column(7,field,names));
            var send=new ButtonType("Отправить",ButtonBar.ButtonData.OK_DONE);
            AppDialog.action(dialog,send,"primary");
            AppDialog.action(dialog,new ButtonType("Отмена",ButtonBar.ButtonData.CANCEL_CLOSE),"quiet");
            if(dialog.showAndWait().orElse(null)==send){
                String name=names.getValue();
                task(()->api.post("/places/"+place+"/share/"+recipients.get(name),Map.of()),r->notice.setText("Отправлено @"+name));
            }
        });
    }
    private void find() {
        String q=search.getText().strip().toLowerCase(Locale.ROOT);matches.hide();
        if(q.isBlank()) {search.requestFocus();return;}
        matches.getItems().clear();
        String[] pair=q.split("[,;\\s]+");
        if(pair.length==2) try {
            double a=Double.parseDouble(pair[0]),o=Double.parseDouble(pair[1]);
            if(Math.abs(a)<=85.05113&&Math.abs(o)<=180){
                suggestion(coords(a,o),()->go(a,o));matches.show(search,Side.BOTTOM,0,4);return;
            }
        } catch(NumberFormatException ignored) {}
        map.landmarks.sites.stream().filter(s->(s.name()+" "+s.city()).toLowerCase(Locale.ROOT).contains(q)).limit(6)
                .forEach(s->suggestion("◆  "+s.name()+" · "+s.city(),()->{navigate(Page.MAP);map.focusSite(s);landmark(s);}));
        for(var p:saved) if(p.path("title").asText().toLowerCase(Locale.ROOT).contains(q)&&matches.getItems().size()<10)
            suggestion("◇  "+p.path("title").asText(),()->openPlace(p));
        map.atlas.cities.stream().filter(c->(Objects.toString(c.name(),"")+" "+c.english()).toLowerCase(Locale.ROOT).contains(q))
                .limit(8).forEach(c->suggestion(c.name(),()->go(c.lat(),c.lon())));
        var state=new MenuItem("Поиск адресов…");state.setDisable(true);matches.getItems().add(state);
        matches.show(search,Side.BOTTOM,0,4);
        int version=++searchVersion;
        String query=search.getText().strip();
        pendingSearch=searchWorker.submit(()->{
            try{
                var hits=addresses.find(query);
                Platform.runLater(()->{
                    if(version!=searchVersion||!matches.isShowing())return;
                    if(hits.isEmpty()){state.setText("Адрес не найден. Уточните город или улицу.");return;}
                    state.setText("Адреса · Photon / © OpenStreetMap");
                    matches.getItems().remove(state);matches.getItems().addFirst(state);
                    int rowIndex=1;
                    for(var hit:hits){
                        var title=label(hit.name(),"address-title");title.setWrapText(false);
                        var details=label(hit.context(),"muted");details.setWrapText(false);
                        var item=new CustomMenuItem(column(1,title,details));
                        ((Region)item.getContent()).setMaxWidth(Math.clamp(search.getWidth(),230,525));
                        item.setOnAction(e->{navigate(Page.MAP);map.moved=true;
                            map.focus(hit.lat(),hit.lon(),hit.zoom(map.getWidth(),map.getHeight()));notice.setText(hit.name());});
                        matches.getItems().add(rowIndex++,item);
                    }
                });
            }catch(InterruptedException ex){Thread.currentThread().interrupt();}
            catch(Exception ex){Platform.runLater(()->{if(version==searchVersion)state.setText("Адресный поиск недоступен. Проверьте интернет.");});}
        });
    }
    private void suggestion(String name,Runnable action) {var item=new MenuItem(name);item.setOnAction(e->action.run());matches.getItems().add(item);}
    private void go(double lat,double lon) {navigate(Page.MAP);map.focus(lat,lon,12);notice.setText("Щёлкните по карте, чтобы выбрать точку");}


    private void restoreLogin() {
        int version = ++loginVersion;
        fetch(() -> {
            String token = remembered.read();
            if (token.isEmpty()) return null;
            var client = new Api();
            client.token = token;
            try {
                String login = client.get("/profile").path("login").asText();
                if (login.isBlank()) throw new IOException("Не удалось подтвердить сохранённый аккаунт.");
                return new RestoredLogin(token, login);
            } catch (Api.ResponseError e) {
                if (e.status == 401) {
                    remembered.forget(token);
                    throw new IOException("Сеанс завершён. Войдите в аккаунт ещё раз.");
                }
                throw e;
            }
        }, session -> {
            if (version != loginVersion || session == null) return;
            startSession(session.token(), session.login());
            navigate(page);
        }, message -> {
            if (version != loginVersion) return;
            report(message);
            retryLogin.playFromStart();
        });
    }

    private void startSession(String token, String login) {
        api.token = token;
        user = login;
        invitations.playFromStart();checkGameInvites();
        sidebar();
        fetch(() -> api.get("/places"), rows -> {
            if (!api.token.equals(token)) return;
            var list = new ArrayList<JsonNode>();
            rows.forEach(list::add);
            saved = List.copyOf(list);
        }, message -> { if (api.token.equals(token)) report(message); });
        feed.start(token, this::snapshot, online -> mapStatus.setText(online ? "Карта друзей онлайн" : "Восстанавливаем связь…"));
    }

    private void signOut() {
        var ending = new Api();
        ending.token = api.token;
        try { remembered.forget(ending.token); }
        catch (IOException ex) { report("Не удалось удалить сохранённый вход. Повторите выход."); return; }
        loginVersion++;
        retryLogin.stop();
        invitations.stop();gameBadge.setText("");gameBadge.setVisible(false);
        feed.stop(); friendRows=null; friendList=null; dismissedRequests.clear(); displayRequests();
        map.clearPlaces(); mapStatus.setText(""); api.token=""; user=""; saved=List.of();
        reset(); sidebar(); navigate(Page.MAP);
        fetch(() -> ending.post("/logout", Map.of()), ignored -> {}, message -> {
            if (user.isEmpty()) report("Вы вышли на этом устройстве. Сервер не подтвердил завершение сеанса.");
        });
    }

    private void auth(Runnable done) {
        if(loginDialog!=null)return;
        loginVersion++; retryLogin.stop();
        var dialog=AppDialog.<Void>create(stage,"Аккаунт GeoLink",AppDialog.Icon.ACCOUNT,390);
        loginDialog=dialog;
        var header=dialog.getDialogPane().getHeader();
        header.lookup(".dialog-grip").setId("account-window-grip");
        header.lookup(".dialog-close").setId("account-window-close");
        var name=new TextField();name.setPromptText("Логин");name.setId("login");
        var pass=new PasswordField();pass.setPromptText("Пароль");pass.setId("password");
        var remember = new CheckBox("Запомнить аккаунт"); remember.setId("remember-account");
        var error=label("","error"); var form=column(10,name,pass,remember,
                label("Для регистрации укажите логин от 3 символов и пароль от 8 символов.","muted"),error);
        Runnable sign=()->credentials(dialog,form,name,pass,error,false,remember.isSelected(),done);
        var enter=button("Войти","primary",sign); enter.setDefaultButton(true);pass.setOnAction(e->sign.run());
        form.getChildren().add(row(8,enter,button("Регистрация","quiet",()->credentials(dialog,form,name,pass,error,true,remember.isSelected(),done))));
        dialog.getDialogPane().setContent(form);
        AppDialog.action(dialog,ButtonType.CANCEL,"quiet").setText("Закрыть");
        dialog.setOnHidden(e->loginDialog=null);dialog.show();name.requestFocus();
    }
    private void credentials(Dialog<Void> dialog,VBox form,TextField name,PasswordField pass,Label error,boolean register,boolean remember,Runnable done) {
        if(form.isDisabled())return;
        var data=Map.of("login",name.getText(),"password",pass.getText());
        form.setDisable(true);
        fetch(()->api.post(register?"/register":"/login",data),r->{
            if(!dialog.isShowing())return;
            String token = r.path("token").asText();
            String warning = null;
            try {
                if (remember) remembered.save(token);
                else remembered.forget(null);
            } catch (IOException ex) {
                warning = remember ? "Вы вошли, но Windows не удалось запомнить аккаунт." : "Не удалось очистить предыдущий сохранённый вход.";
            }
            dialog.close();
            startSession(token, r.path("login").asText());
            done.run();
            if (warning != null) report(warning);
        },message->{form.setDisable(false);error.setText(message);});
    }
    private void report(String text) {notice.setText(text);}
    private <T> void task(Callable<T> call,Consumer<T> success) {
        if(busy)return;
        busy=true;root.setDisable(true);
        fetch(call,r->{busy=false;root.setDisable(false);success.accept(r);},e->{busy=false;root.setDisable(false);report(e);});
    }
    private <T> void fetch(Callable<T> call,Consumer<T> success,Consumer<String> failure) {
        worker.execute(()->{
            try {T value=call.call();Platform.runLater(()->success.accept(value));}
            catch(Exception ex) {Platform.runLater(()->failure.accept(Objects.toString(ex.getMessage(),"Ошибка соединения.")));}
        });
    }
    static String css() {return Workspace.class.getResource("/theme.css").toExternalForm();}
}
