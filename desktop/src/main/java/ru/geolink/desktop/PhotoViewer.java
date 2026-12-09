package ru.geolink.desktop;

import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.Button;
import javafx.scene.image.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import javafx.stage.*;
import java.io.ByteArrayInputStream;

final class PhotoViewer {
    static void open(Stage owner,byte[] data) {
        open(owner,PhotoDeck.local(java.util.List.of(data),0));
    }
    static void open(Stage owner,PhotoDeck deck) {
        var window=new Stage(StageStyle.UNDECORATED);window.initOwner(owner);window.initModality(Modality.WINDOW_MODAL);
        window.setTitle("Фотография места");window.setFullScreenExitHint("");
        var image=new PhotoCarousel(window,deck,true);
        var frame=new StackPane();frame.getStyleClass().add("photo-viewer");
        window.setOnHidden(e->{frame.getChildren().clear();window.setScene(null);});
        Button close=Ui.button("Закрыть   ×","quiet",window::close);close.setId("close-photo");
        frame.getChildren().addAll(image,close);StackPane.setAlignment(close,Pos.TOP_RIGHT);StackPane.setMargin(close,new Insets(18));
        var scene=new Scene(frame,840,570);Appearance.styleOwned(frame, owner);
        scene.setOnKeyPressed(e->{if(e.getCode()==KeyCode.ESCAPE)window.close();});
        window.setScene(scene);window.setFullScreen(true);
        window.fullScreenProperty().addListener((o,was,is)->{if(was&&!is&&window.isShowing())window.close();});
        window.show();Motion.reveal(image,0,5);
    }
}
