package ru.geolink.desktop;

import javafx.animation.*;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.effect.DropShadow;
import javafx.scene.layout.*;
import javafx.scene.paint.*;
import javafx.scene.shape.*;
import javafx.stage.*;
import javafx.util.Duration;

final class Motion {
    static final Interpolator EASE=Interpolator.SPLINE(.18,.78,.23,1);
    private static final Object ENTRANCE=new Object(), FEEDBACK=new Object();
    static final boolean enabled=!"false".equalsIgnoreCase(System.getProperty("geolink.motion"));
    static void reveal(Node node,double x,double y){
        if(!enabled||node==null)return;
        var old=(Animation)node.getProperties().remove(ENTRANCE);if(old!=null)old.stop();
        node.setOpacity(.20);node.setTranslateX(x);node.setTranslateY(y);
        var timeline=new Timeline(new KeyFrame(Duration.millis(230),
                new KeyValue(node.opacityProperty(),1,EASE),new KeyValue(node.translateXProperty(),0,EASE),new KeyValue(node.translateYProperty(),0,EASE)));
        node.getProperties().put(ENTRANCE,timeline);timeline.setOnFinished(e->node.getProperties().remove(ENTRANCE));timeline.play();
    }
    static final class Visibility {
        private final Node node;
        private final Runnable whenHidden;
        private final FadeTransition fade;
        private boolean wanted;
        Visibility(Node node,Runnable whenHidden){
            this.node=node;this.whenHidden=whenHidden;
            fade=new FadeTransition(Duration.millis(260),node);
            fade.setInterpolator(Interpolator.EASE_BOTH);
            fade.setOnFinished(e->{if(!wanted)finishHiding();});
            node.setVisible(false);node.setOpacity(0);
        }
        void set(boolean show,boolean animate){
            if(wanted==show && (animate || !node.isVisible() || show))return;
            wanted=show;
            double from=node.getOpacity(),to=show?1:0;
            fade.stop();
            if(show)node.setVisible(true);
            if(!animate||!enabled||Math.abs(to-from)<.005){
                node.setOpacity(to);if(!show)finishHiding();return;
            }
            fade.setDuration(Duration.millis(Math.max(65,260*Math.abs(to-from))));
            fade.setFromValue(from);fade.setToValue(to);fade.playFromStart();
        }
        private void finishHiding(){node.setVisible(false);node.setOpacity(0);whenHidden.run();}
    }
    static void button(ButtonBase button){
        if(!enabled)return;
        Runnable update=()->{
            Animation old=(Animation)button.getProperties().remove(FEEDBACK);if(old!=null)old.stop();
            double scale=button.isPressed()?.965:button.isHover()?1.015:1;
            var anim=new Timeline(new KeyFrame(Duration.millis(button.isPressed()?80:145),
                    new KeyValue(button.scaleXProperty(),scale,EASE),new KeyValue(button.scaleYProperty(),scale,EASE)));
            button.getProperties().put(FEEDBACK,anim);anim.setOnFinished(e->button.getProperties().remove(FEEDBACK));anim.play();
        };
        button.hoverProperty().addListener(o->update.run());button.pressedProperty().addListener(o->update.run());
    }

    static HBox brand(){ return brand(null); }
    static HBox brand(javafx.beans.value.ObservableDoubleValue launchShine){
        var base=Ui.label("GeoLink","brand");var shine=Ui.label("GeoLink","brand");
        shine.setStyle("-fx-text-fill: #fb8faa;");shine.setMouseTransparent(true);
        var band=new Rectangle(38,50);
        band.setFill(new LinearGradient(0,0,1,.15,true,CycleMethod.NO_CYCLE,
                new Stop(0,Color.TRANSPARENT),new Stop(.5,Color.WHITE),new Stop(1,Color.TRANSPARENT)));
        shine.setClip(band);var word=new StackPane(base,shine);
        var core=new Circle(3.5,Color.web("#e96691"));
        var halo=new Circle(6.4,Color.web("#f19bb9",.20));
        core.setEffect(new DropShadow(8,Color.web("#f093ad",.82)));
        var light=new StackPane(halo,core);light.setMinWidth(15);
        var brand=new HBox(7,light,word);brand.setAlignment(Pos.CENTER_LEFT);brand.setId("geolink-brand");
        band.setTranslateX(-40);
        if (launchShine != null) {
            band.translateXProperty().bind(launchShine);
            return brand;
        }
        if(!enabled)return brand;
        var sweep=new Timeline(new KeyFrame(Duration.ZERO,new KeyValue(band.translateXProperty(),-40)),
                new KeyFrame(Duration.millis(1220),new KeyValue(band.translateXProperty(),130,Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.millis(5300),new KeyValue(band.translateXProperty(),130)));
        var pulse=new Timeline(new KeyFrame(Duration.ZERO,new KeyValue(halo.scaleXProperty(),.88),new KeyValue(halo.scaleYProperty(),.88),new KeyValue(light.opacityProperty(),.82)),
                new KeyFrame(Duration.millis(1420),new KeyValue(halo.scaleXProperty(),1.16,Interpolator.EASE_BOTH),
                        new KeyValue(halo.scaleYProperty(),1.16,Interpolator.EASE_BOTH),new KeyValue(light.opacityProperty(),1,Interpolator.EASE_BOTH)));
        pulse.setAutoReverse(true);pulse.setCycleCount(Animation.INDEFINITE);sweep.setCycleCount(Animation.INDEFINITE);
        brand.sceneProperty().addListener((o,prior,scene)->{if(scene==null){sweep.stop();pulse.stop();}else{sweep.playFromStart();pulse.playFromStart();}});
        return brand;
    }
}
