package ru.geolink.desktop;

import javafx.animation.*;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.layout.*;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.util.Duration;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

final class PhotoCarousel extends StackPane {
    private static final ExecutorService images=Executors.newFixedThreadPool(3,Thread.ofPlatform().daemon().factory());
    private final StackPane film=new StackPane();
    private final Label count=Ui.label("","frame-count"), state=Ui.label("","frame-state");
    private final Button left,right,retry;
    private final Stage stage;
    private final PhotoDeck deck;
    private final boolean large;
    private final ChangeListener<PhotoDeck.Position> changed=(o,old,now)->render(old,now);
    private final Map<Integer,Image> cache=new LinkedHashMap<>(4,.75f,true);
    private Future<?> pending;
    private Timeline transition;
    private ImageView current;
    private int serial;
    PhotoCarousel(Stage stage,PhotoDeck deck,boolean large){
        this.stage=stage;this.deck=deck;this.large=large;
        getStyleClass().add("photo-carousel");setId(large?"fullscreen-gallery":"place-gallery");
        if(!large){setMinHeight(150);setPrefHeight(164);setMaxHeight(164);}
        var clip=new Rectangle();clip.widthProperty().bind(film.widthProperty());clip.heightProperty().bind(film.heightProperty());film.setClip(clip);
        left=arrow(false,()->deck.step(-1));right=arrow(true,()->deck.step(1));
        align(left,Pos.CENTER_LEFT,7);align(right,Pos.CENTER_RIGHT,7);align(count,Pos.BOTTOM_CENTER,6);
        retry=Ui.button("Повторить","quiet",()->load(0));state.setMouseTransparent(true);
        var message=new VBox(5,state,retry);message.setAlignment(Pos.CENTER);message.setMaxSize(USE_PREF_SIZE,USE_PREF_SIZE);message.setPickOnBounds(false);
        count.setMouseTransparent(true);getChildren().addAll(film,message,left,right,count);
        if(!large){film.setCursor(javafx.scene.Cursor.HAND);film.setOnMouseClicked(e->openFull());}
        sceneProperty().addListener((o,old,scene)->{
            if(old!=null){deck.position.removeListener(changed);cancel();cache.clear();}
            if(scene!=null){deck.position.addListener(changed);render(null,deck.position.get());}
        });
    }
    static Button arrow(boolean forward,Runnable action){
        Button button=Ui.button(forward?"❯":"❮","gallery-arrow",action);
        button.setAccessibleText(forward?"Следующее фото":"Предыдущее фото");
        button.setId(forward?"gallery-next":"gallery-prev");return button;
    }
    private static void align(javafx.scene.Node n,Pos position,int inset){setAlignment(n,position);setMargin(n,new Insets(inset));}
    void openFull(){if(deck.position.get().count()>0)PhotoViewer.open(stage,deck);}
    private void render(PhotoDeck.Position old,PhotoDeck.Position now){
        boolean many=now.count()>1;for(var n:List.of(left,right,count)){n.setVisible(many);n.setManaged(many);}
        count.setText((now.index()+1)+" / "+now.count());
        if(old!=null&&now.index()==old.index()&&current!=null)return;
        int direction=old==null?0:Integer.compare(now.index(),old.index());
        if(old!=null&&now.count()>2&&Math.abs(now.index()-old.index())==now.count()-1)direction=-direction;
        load(direction);
    }
    private void cancel(){
        serial++;if(pending!=null)pending.cancel(true);
        if(transition!=null)transition.stop();
    }
    private void load(int direction){
        cancel();int ticket=serial;int index=deck.index();
        if(current!=null){current.setTranslateX(0);current.setOpacity(1);film.getChildren().setAll(current);}
        retry.setVisible(false);retry.setManaged(false);state.setVisible(false);
        if(deck.position.get().count()==0)return;
        Image cached=cache.get(index);if(cached!=null){display(cached,direction);return;}
        if(current==null){state.setText("Загрузка…");state.setVisible(true);}
        var source=deck.source();
        pending=images.submit(()->{
            try{
                var image=new Image(new ByteArrayInputStream(source.call()),large?0:520,large?0:350,true,true);
                if(image.isError())throw new IOException("Не удалось открыть изображение");
                Platform.runLater(()->{
                    if(serial!=ticket)return;
                    cache.put(index,image);if(cache.size()>(large?2:4))cache.remove(cache.keySet().iterator().next());
                    display(image,direction);
                });
            } catch(Exception ex){Platform.runLater(()->{if(serial==ticket){state.setText("Фото недоступно");state.setVisible(true);retry.setManaged(true);retry.setVisible(true);}});}
        });
    }
    private void display(Image image,int direction){
        state.setVisible(false);var previous=current;current=new ImageView(image);current.setPreserveRatio(true);current.setSmooth(true);
        current.fitWidthProperty().bind(film.widthProperty());current.fitHeightProperty().bind(film.heightProperty());
        if(previous==null||!Motion.enabled){film.getChildren().setAll(current);if(previous==null)Motion.reveal(current,0,3);return;}
        film.getChildren().setAll(previous,current);
        double distance=direction*Math.min(95,Math.max(28,film.getWidth()*.28));
        current.setOpacity(0);current.setTranslateX(distance);
        transition=new Timeline(new KeyFrame(Duration.millis(245),
                new KeyValue(current.opacityProperty(),1,Motion.EASE),new KeyValue(current.translateXProperty(),0,Motion.EASE),
                new KeyValue(previous.opacityProperty(),0,Motion.EASE),new KeyValue(previous.translateXProperty(),-distance*.65,Motion.EASE)));
        transition.setOnFinished(e->film.getChildren().remove(previous));transition.play();
    }
}
