package ru.geolink.desktop;

import javafx.geometry.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;

final class Ui {
    static Label label(String text,String style) {
        var node=new Label(text); node.getStyleClass().add(style); node.setWrapText(true); return node;
    }
    static Button button(String text,String style,Runnable action) {
        var b=new Button(text); b.getStyleClass().add(style); b.setOnAction(e->action.run());Motion.button(b);return b;
    }
    static VBox column(double gap,Node... nodes) {
        return new VBox(gap,nodes);
    }
    static Region spring() {
        var space=new Region(); VBox.setVgrow(space,Priority.ALWAYS); HBox.setHgrow(space,Priority.ALWAYS); return space;
    }
    static HBox row(double gap,Node... nodes) {
        var box=new HBox(gap,nodes); box.setAlignment(Pos.CENTER_LEFT); return box;
    }
    static ScrollPane scroll(Node content) {
        var pane=new ScrollPane(content); pane.setFitToWidth(true); pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER); return pane;
    }
    static Button wide(Button b) { b.setMaxWidth(Double.MAX_VALUE); return b; }
}
