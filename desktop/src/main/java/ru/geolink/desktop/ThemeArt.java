package ru.geolink.desktop;

import javafx.beans.binding.Bindings;
import javafx.geometry.Rectangle2D;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.*;

final class ThemeArt {
    private static final Image PORTRAIT=new Image(ThemeArt.class.getResource("/character.jpg").toExternalForm());

    private static final Image NIGHT_PORTRAIT = new Image(ThemeArt.class.getResource("/character-night.png").toExternalForm(), 560, 800, true, true);

    private static ImageView cover(StackPane card, Image image) {
        var picture = new ImageView(image);
        picture.setManaged(false); picture.setMouseTransparent(true); picture.setSmooth(true);
        picture.fitWidthProperty().bind(card.widthProperty()); picture.fitHeightProperty().bind(card.heightProperty());
        picture.viewportProperty().bind(Bindings.createObjectBinding(() -> {
            double ratio = Math.max(1, card.getWidth()) / Math.max(1, card.getHeight());
            double w = Math.min(image.getWidth(), image.getHeight()*ratio), h = w/ratio;
            return new Rectangle2D((image.getWidth()-w)*.5,(image.getHeight()-h)*.31,w,h);
        }, card.widthProperty(), card.heightProperty()));
        return picture;
    }

    static StackPane portrait(Region workspace, Appearance appearance){
        var card=new StackPane();card.setMinWidth(0);card.setId("character-card");card.getStyleClass().add("character-card");
        var height=Bindings.createDoubleBinding(()->Math.clamp(workspace.getHeight()-535,36,214),workspace.heightProperty());
        card.minHeightProperty().bind(height);card.prefHeightProperty().bind(height);card.maxHeightProperty().bind(height);
        var picture = cover(card, PORTRAIT);
        var nightPicture = cover(card, NIGHT_PORTRAIT);
        nightPicture.opacityProperty().bind(appearance.nightAmount);
        picture.setBlendMode(BlendMode.MULTIPLY);picture.setMouseTransparent(true);
        var glow=new Circle(64,Color.web("#ffffff",.55));glow.setTranslateX(-28);glow.setTranslateY(38);
        var star=star(6,"#e7849c");star.setTranslateX(20);star.setTranslateY(19);
        StackPane.setAlignment(glow,Pos.BOTTOM_LEFT);StackPane.setAlignment(star,Pos.TOP_LEFT);
        card.getChildren().addAll(glow,picture,star,nightPicture);StackPane.setAlignment(picture,Pos.TOP_CENTER);
        clip(card,17);return card;
    }
    static void clip(Region pane,double radius){
        var clip=new Rectangle();clip.widthProperty().bind(pane.widthProperty());clip.heightProperty().bind(pane.heightProperty());
        clip.setArcWidth(2*radius);clip.setArcHeight(2*radius);pane.setClip(clip);
    }
    private static SVGPath shape(String path,String fill){
        var s=new SVGPath();s.setContent(path);s.setFill(Color.web(fill));return s;
    }
    private static Polygon star(double r,String color){
        var s=new Polygon(0d,-r,r*.26,-r*.26,r,0d,r*.26,r*.26,0d,r,-r*.26,r*.26,-r,0d,-r*.26,-r*.26);
        s.setFill(Color.web(color));return s;
    }
    static StackPane emptyPlace(){
        var card=new StackPane();card.getStyleClass().add("place-illustration");card.setPrefHeight(130);card.setMinHeight(116);
        var a=shape("M 8 64 L 43 49 L 43 94 L 8 108 Z","#ceebf1");
        var b=shape("M 43 49 L 80 62 L 80 107 L 43 94 Z","#e5daee");
        var c=shape("M 80 62 L 113 47 L 113 92 L 80 107 Z","#b7dfeb");
        a.getStyleClass().add("map-fold-left"); b.getStyleClass().add("map-fold-center"); c.getStyleClass().add("map-fold-right");
        var track=shape("M 19 86 Q 35 70 50 80 T 91 80","#ffffff");track.setFill(null);track.setStroke(Color.WHITE);
        track.setStrokeWidth(3);track.getStrokeDashArray().addAll(4d,4d);
        var pin=shape("M 64 72 C 58 64 43 48 43 36 A 21 21 0 0 1 85 36 C 85 48 70 65 64 72 Z","#d6537c");
        var center=new Circle(64,36,7,Color.web("#fff9fc"));
        var glint=star(6,"#ebb25b");glint.setTranslateX(100);glint.setTranslateY(29);
        var art=new Group(a,b,c,track,pin,center,glint);card.getChildren().add(art);return card;
    }
    static Region navIcon(String name){
        String path=switch(name){
            case "MAP" -> "M12 21s7-6 7-12a7 7 0 1 0-14 0c0 6 7 12 7 12z M15 9a3 3 0 1 1-6 0a3 3 0 0 1 6 0z";
            case "GAME" -> "M5 7h14l2 10q0 4-4 1l-2-2H9l-2 2q-4 3-4-1z M7 11v4 M5 13h4 M16 11h1 M18 14h1";
            case "MINE" -> "M6 3h12v18l-6-4-6 4z";
            case "INBOX" -> "M3 14l3-9h12l3 9v5H3z M3 14h5l2 2h4l2-2h5";
            case "FRIENDS" -> "M14 7a3 3 0 1 1-6 0a3 3 0 0 1 6 0z M4 20v-2a7 7 0 0 1 14 0v2 M17 5a3 3 0 0 1 0 6 M20 14q2 1 2 5";
            default -> "M16 7a4 4 0 1 1-8 0a4 4 0 0 1 8 0z M4 21v-2a8 8 0 0 1 16 0v2z";
        };
        var icon=new SVGPath();icon.setContent(path);icon.getStyleClass().add("nav-line");icon.setFill(null);
        icon.setStrokeWidth(1.65);icon.setStrokeLineCap(StrokeLineCap.ROUND);icon.setStrokeLineJoin(StrokeLineJoin.ROUND);
        var slot=new StackPane(icon);slot.setMinSize(22,22);slot.setPrefSize(22,22);return slot;
    }
}
