package ru.geolink.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static ru.geolink.desktop.Ui.*;

final class ProfilePane extends VBox {
    private final Stage stage;
    private final Api api;
    private final Executor executor;
    private final BooleanSupplier active;
    private final Consumer<JsonNode> openPlace;
    private final boolean own;
    private final String path;
    private final Label status=label("","error");
    private final VBox placeList=column(6);
    private JsonNode data;
    private JsonNode latestMap;
    private int loadVersion;

    ProfilePane(Stage stage,Api api,Executor executor,BooleanSupplier active,Consumer<JsonNode> openPlace,long id,boolean own) {
        super(14);this.stage=stage;this.api=api;this.executor=executor;this.active=active;this.openPlace=openPlace;
        this.own=own;path=own?"/profile":"/profiles/"+id;
        getStyleClass().add("page");getChildren().addAll(label("Профиль","heading"),label("Загрузка…","muted"),status);load();
    }
    private <T> void request(Callable<T> work,Consumer<T> done,Consumer<String> fail) {
        executor.execute(()->{
            try{T result=work.call();Platform.runLater(()->{if(active.getAsBoolean())done.accept(result);});}
            catch(Exception e){Platform.runLater(()->{if(active.getAsBoolean())fail.accept(Objects.toString(e.getMessage(),"Ошибка загрузки"));});}
        });
    }
    private void load(){
        int version=++loadVersion;
        request(()->api.get(path),profile->{if(version==loadVersion){data=profile;render();}},err->{
            if(version==loadVersion)getChildren().setAll(label(err,"error"),button("Повторить","quiet",this::load));
        });
    }
    private String memberPath(){return "/profiles/"+data.path("id").asLong();}
    private Image image(byte[] bytes,double width,double height){
        return new Image(new ByteArrayInputStream(bytes),width,height,true,true);
    }
    private Button photoButton(String preview,String full,String name,double w,double h){
        var image=new ImageView();image.setFitWidth(w);image.setFitHeight(h);image.setPreserveRatio(true);
        var b=new Button();Motion.button(b);b.getStyleClass().add("pin-photo");b.setGraphic(image);b.setAccessibleText(name);
        b.setMinSize(w+6,h+6);b.setTooltip(new Tooltip(name));
        b.setOnAction(e->{b.setDisable(true);request(()->api.bytes(full),bytes->{b.setDisable(false);PhotoViewer.open(stage,bytes);},err->{b.setDisable(false);status.setText(err);});});
        request(()->image(api.bytes(preview),w*2,h*2),image::setImage,err->b.setTooltip(new Tooltip(err)));
        return b;
    }
    private void render(){
        String login=data.path("login").asText();
        var header=column(3,label(own?"МОЙ ПРОФИЛЬ":"ПРОФИЛЬ ДРУГА","eyebrow"),label("@"+login,"heading"));
        var identity=row(14);identity.getStyleClass().add("card");
        if(data.path("avatar").asBoolean())identity.getChildren().add(photoButton(memberPath()+"/avatar",memberPath()+"/avatar","Фото профиля",80,80));
        else {var initial=label(login.substring(0,1).toUpperCase(Locale.ROOT),"profile-initial");initial.setAlignment(Pos.CENTER);initial.setMinSize(72,72);identity.getChildren().add(initial);}
        identity.getChildren().add(header);
        var description=label(data.path("bio").asText().isBlank()?"Описание пока не добавлено":data.path("bio").asText(),"body");description.setId("profile-bio");
        status.setText("");getChildren().setAll(identity,description,status);Motion.reveal(identity,0,5);
        if(own)getChildren().add(button("Редактировать профиль","quiet",this::edit));
        var photos=row(8,label("Фотографии","subhead"),spring());
        if(own)photos.getChildren().add(button("Добавить фото","quiet",this::addPhoto));
        getChildren().add(photos);
        if(data.path("photos").isEmpty())getChildren().add(label("Альбом пока пуст.","muted"));
        else {
            var album=new FlowPane(10,10);album.setId("profile-album");
            for(var photo:data.path("photos")){
                long id=photo.asLong();String url=memberPath()+"/photos/"+id;
                var tile=column(4,photoButton(url+"/thumb",url+"/image","Открыть фотографию",108,80));
                if(own)tile.getChildren().add(button("Убрать","link",()->removePhoto(id)));
                album.getChildren().add(tile);
            }
            getChildren().add(album);
        }
        getChildren().addAll(new Separator(),label(own?"Мои точки":"Точки друга","subhead"),placeList);
        renderPlaces();
    }
    void updatePlaces(JsonNode rows){latestMap=rows;if(data!=null)renderPlaces();}
    private void renderPlaces(){
        placeList.getChildren().clear();
        for(var place:latestMap==null?data.path("places"):latestMap){
            if(place.path("owner_id").asLong()!=data.path("id").asLong())continue;
            var b=wide(button(place.path("title").asText(),"place-item",()->openPlace.accept(place)));
            b.setAlignment(Pos.CENTER_LEFT);b.setId("profile-place-"+place.path("id").asLong());placeList.getChildren().add(b);
        }
        if(placeList.getChildren().isEmpty())placeList.getChildren().add(label("Доступных точек пока нет.","muted"));
    }
    private void edit(){
        var dialog=AppDialog.<ButtonType>create(stage,"Редактировать профиль",AppDialog.Icon.ACCOUNT,440);
        var bio=new TextArea(data.path("bio").asText());bio.setId("edit-bio");bio.setWrapText(true);bio.setPrefRowCount(4);
        byte[][] selected={null};boolean[] remove={false};
        var hint=label("","muted");var preview=new ImageView();preview.setFitWidth(110);preview.setFitHeight(80);preview.setPreserveRatio(true);
        var choose=button("Выбрать фото","quiet",()->{
            try{byte[] bytes=PhotoFiles.choose(stage);if(bytes!=null){selected[0]=bytes;remove[0]=false;preview.setImage(image(bytes,180,130));hint.setText("Новое фото выбрано");}}
            catch(IOException ex){hint.setText(ex.getMessage());}
        });
        var clear=button("Убрать фото","link",()->{selected[0]=null;remove[0]=true;preview.setImage(null);hint.setText("Фото будет удалено");});
        var save=new ButtonType("Сохранить",ButtonBar.ButtonData.OK_DONE);
        var pane=dialog.getDialogPane();
        pane.setContent(column(8,label("Описание","field-label"),bio,label("Фото профиля","field-label"),row(8,choose,clear),preview,hint));
        AppDialog.action(dialog,save,"primary").disableProperty().bind(javafx.beans.binding.Bindings.length(bio.textProperty()).greaterThan(1000));
        AppDialog.action(dialog,new ButtonType("Отмена",ButtonBar.ButtonData.CANCEL_CLOSE),"quiet");
        if(dialog.showAndWait().orElse(null)!=save)return;
        var edit=new HashMap<String,Object>();edit.put("bio",bio.getText());edit.put("avatar",selected[0]);edit.put("removeAvatar",remove[0]);
        mutate(()->api.post("/profile",edit));
    }
    private void addPhoto(){
        try{byte[] bytes=PhotoFiles.choose(stage);if(bytes!=null)mutate(()->api.post("/profile/photos",Map.of("photo",bytes)));}
        catch(IOException e){status.setText(e.getMessage());}
    }
    private void removePhoto(long id){
        if(confirm(stage,"Убрать фотографию из альбома?","Фотография исчезнет из вашего профиля.","Убрать"))
            mutate(()->api.delete("/profile/photos/"+id));
    }
    private void mutate(Callable<JsonNode> action){
        setDisable(true);request(action,r->{setDisable(false);load();},err->{setDisable(false);status.setText(err);});
    }
    static boolean confirm(Stage owner,String title,String detail,String action){
        var confirm=new ButtonType(action,ButtonBar.ButtonData.OK_DONE);
        var cancel=new ButtonType("Отмена",ButtonBar.ButtonData.CANCEL_CLOSE);
        var dialog=AppDialog.<ButtonType>create(owner,title,AppDialog.Icon.DELETE,410);
        dialog.getDialogPane().setContent(column(0,label(detail,"body")));
        AppDialog.action(dialog,confirm,"danger").setDefaultButton(false);
        AppDialog.action(dialog,cancel,"quiet").setDefaultButton(true);
        return dialog.showAndWait().orElse(cancel)==confirm;
    }
}
