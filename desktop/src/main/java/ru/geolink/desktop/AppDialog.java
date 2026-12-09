package ru.geolink.desktop;

import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.SVGPath;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import static ru.geolink.desktop.Ui.*;

final class AppDialog {
    enum Icon {
        ACCOUNT("M12 12a4 4 0 1 0 0-8a4 4 0 0 0 0 8 M4 21v-2a6 6 0 0 1 6-6h4a6 6 0 0 1 6 6v2"),
        DELETE("M4 7h16 M9 7V4h6v3 M6 7l1 13h10l1-13 M10 10v7 M14 10v7"),
        SEND("M3 10l18-7-6 18-4-7-8-4z M11 14L21 3");
        final String path;
        Icon(String path){this.path=path;}
    }

    static <T> Dialog<T> create(Window owner, String title, Icon icon, double width) {
        var dialog=new Dialog<T>();
        dialog.initOwner(owner);
        dialog.initStyle(StageStyle.UNDECORATED);
        dialog.setTitle(title);
        var pane=dialog.getDialogPane();
        Appearance.styleOwned(pane,owner);
        pane.getStyleClass().add("app-dialog");
        pane.setPrefWidth(width);
        pane.setHeader(header(dialog, icon));
        dialog.addEventHandler(DialogEvent.DIALOG_SHOWN,e->Motion.reveal(pane.getContent(),0,4));
        return dialog;
    }

    private static HBox header(Dialog<?> dialog, Icon icon) {
        var glyph=new SVGPath();glyph.setContent(icon.path);
        glyph.getStyleClass().add("dialog-glyph");
        var badge=new StackPane(glyph);badge.getStyleClass().add("dialog-badge");
        var title=label(dialog.getTitle(),"dialog-title");
        title.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(title, Priority.ALWAYS);
        var grip=row(12,badge,title);
        grip.getStyleClass().add("dialog-grip");
        HBox.setHgrow(grip, Priority.ALWAYS);
        var offset=new double[2];
        grip.setOnMousePressed(e->{
            if(e.isPrimaryButtonDown()){offset[0]=e.getScreenX()-dialog.getX();offset[1]=e.getScreenY()-dialog.getY();}
        });
        grip.setOnMouseDragged(e->{
            if(e.isPrimaryButtonDown()){dialog.setX(e.getScreenX()-offset[0]);dialog.setY(e.getScreenY()-offset[1]);}
        });
        var close=button("×","dialog-close",dialog::close);
        close.setAccessibleText("Закрыть окно");
        var header=row(10,grip,close);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("dialog-header");
        return header;
    }

    static Button action(Dialog<?> dialog, ButtonType type, String style) {
        var pane=dialog.getDialogPane();
        pane.getButtonTypes().add(type);
        var button=(Button)pane.lookupButton(type);
        button.getStyleClass().add(style);
        Motion.button(button);
        return button;
    }
}
