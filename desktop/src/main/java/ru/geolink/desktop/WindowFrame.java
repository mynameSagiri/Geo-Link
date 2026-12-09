package ru.geolink.desktop;

import javafx.animation.Interpolator;
import javafx.animation.Transition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.ImageView;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;
import javafx.util.Duration;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.*;
import javafx.scene.shape.Circle;
import javafx.stage.Stage;

final class WindowFrame extends BorderPane {
    private final Stage stage;
    private double pressX,pressY,left,top,width,height;
    private Cursor resizing;
    private boolean dragging;
    private final ImageView outgoingTheme = new ImageView();
    private Transition themeReveal;

    WindowFrame(Stage stage,Node content){
        this.stage=stage;
        var mark=new Circle(3);mark.getStyleClass().add("window-mark");
        var title=new Label("GeoLink Desktop");title.getStyleClass().add("window-name");
        var grip=new HBox(8,mark,title);
        grip.setId("window-grip");grip.setAlignment(Pos.CENTER_LEFT);
        grip.setPadding(new Insets(0,0,0,15));HBox.setHgrow(grip,Priority.ALWAYS);
        grip.setOnMousePressed(e->{
            if(e.getButton()!=MouseButton.PRIMARY)return;
            remember(e);dragging=false;
        });
        grip.setOnMouseDragged(e->{
            if(!e.isPrimaryButtonDown())return;
            if(!dragging && Math.hypot(e.getScreenX()-pressX,e.getScreenY()-pressY)<4)return;
            if(!dragging && stage.isMaximized()){
                double fraction=Math.clamp((pressX-left)/width,0,1);
                stage.setMaximized(false);
                left=e.getScreenX()-stage.getWidth()*fraction;top=e.getScreenY()-14;
                pressX=e.getScreenX();pressY=e.getScreenY();
            }
            dragging=true;stage.setX(left+e.getScreenX()-pressX);stage.setY(top+e.getScreenY()-pressY);
        });
        grip.setOnMouseClicked(e->{if(!dragging && e.getButton()==MouseButton.PRIMARY && e.getClickCount()==2)toggleMaximized();});
        var minimize=control("min","—","Свернуть",()->stage.setIconified(true));
        var maximize=control("max","□","Развернуть",this::toggleMaximized);
        stage.maximizedProperty().addListener((obs,old,full)->{
            maximize.setText(full?"❐":"□");String name=full?"Восстановить":"Развернуть";
            maximize.setAccessibleText(name);maximize.getTooltip().setText(name);
        });
        var close=control("close","×","Закрыть",stage::close);
        var bar=new HBox(grip,minimize,maximize,close);bar.getStyleClass().add("window-bar");
        setTop(bar);setCenter(content);getStyleClass().add("window-frame");
        installResize();
    }
    void revealTheme(Button button, Runnable applyTheme) {
        double width = getWidth(), height = getHeight();
        if (!Motion.enabled || !stage.isShowing() || width < 1 || height < 1) {
            clearThemeReveal();
            applyTheme.run();
            return;
        }

        var center = sceneToLocal(button.localToScene(button.getWidth() / 2, button.getHeight() / 2));
        var params = new SnapshotParameters();
        // Capture the visible blend as well if the user reverses the switch mid-transition.
        double scale = Math.min(stage.getRenderScaleX(), Math.sqrt(3_000_000 / (width * height)));
        params.setTransform(new Scale(scale, scale));
        var previous = snapshot(params, null);
        clearThemeReveal();
        outgoingTheme.setImage(previous);
        outgoingTheme.setManaged(false);
        outgoingTheme.setMouseTransparent(true);
        outgoingTheme.setFitWidth(width);
        outgoingTheme.setFitHeight(height);
        var mask = new Rectangle(width, height, Color.BLACK);
        outgoingTheme.setClip(mask);
        getChildren().add(outgoingTheme);
        applyTheme.run();

        double x = center.getX(), y = center.getY();
        double reach = Math.hypot(Math.max(x, width - x), Math.max(y, height - y));
        double feather = Math.max(120, reach * .36);
        themeReveal = new Transition() {
            { setCycleDuration(Duration.millis(640)); setInterpolator(Interpolator.SPLINE(.34,.06,.22,1)); }
            @Override protected void interpolate(double progress) {
                if (width != getWidth() || height != getHeight()) {
                    outgoingTheme.setVisible(false);
                    return;
                }
                double outer = Math.max(.01, progress * (reach + feather));
                double inner = Math.max(0, 1 - feather / outer);
                double centerAlpha = Math.max(0, 1 - outer / feather);
                mask.setFill(new RadialGradient(0, 0, x, y, outer, false, CycleMethod.NO_CYCLE,
                        new Stop(inner, Color.color(0, 0, 0, centerAlpha)), new Stop(1, Color.BLACK)));
            }
        };
        themeReveal.setOnFinished(e -> clearThemeReveal());
        themeReveal.playFromStart();
    }

    private void clearThemeReveal() {
        if (themeReveal != null) {
            themeReveal.stop();
            themeReveal = null;
        }
        getChildren().remove(outgoingTheme);
        outgoingTheme.setImage(null);
        outgoingTheme.setClip(null);
        outgoingTheme.setVisible(true);
    }

    private Button control(String id,String icon,String name,Runnable action){
        var button=new Button(icon);button.setId("window-"+id);button.getStyleClass().add("window-control");
        button.setFocusTraversable(false);button.setAccessibleText(name);button.setTooltip(new Tooltip(name));
        button.setOnAction(e->action.run());return button;
    }
    private void toggleMaximized(){stage.setMaximized(!stage.isMaximized());}
    private void remember(MouseEvent e){
        pressX=e.getScreenX();pressY=e.getScreenY();left=stage.getX();top=stage.getY();width=stage.getWidth();height=stage.getHeight();
    }
    private Cursor edge(double x,double y){
        if(stage.isMaximized()||stage.isFullScreen())return null;
        boolean west=x<5,east=x>=getWidth()-5;
        if(y<4)return west?Cursor.NW_RESIZE:east?Cursor.NE_RESIZE:Cursor.N_RESIZE;
        if(y>=getHeight()-5)return west?Cursor.SW_RESIZE:east?Cursor.SE_RESIZE:Cursor.S_RESIZE;
        return west?Cursor.W_RESIZE:east?Cursor.E_RESIZE:null;
    }
    private void installResize(){
        addEventFilter(MouseEvent.MOUSE_MOVED,e->setCursor(edge(e.getSceneX(),e.getSceneY())));
        addEventFilter(MouseEvent.MOUSE_PRESSED,e->{
            resizing=e.getButton()==MouseButton.PRIMARY?edge(e.getSceneX(),e.getSceneY()):null;
            if(resizing!=null){remember(e);e.consume();}
        });
        addEventFilter(MouseEvent.MOUSE_DRAGGED,e->{
            if(resizing==null)return;
            double dx=e.getScreenX()-pressX,dy=e.getScreenY()-pressY;
            boolean west=resizing==Cursor.W_RESIZE||resizing==Cursor.NW_RESIZE||resizing==Cursor.SW_RESIZE;
            boolean north=resizing==Cursor.N_RESIZE||resizing==Cursor.NW_RESIZE||resizing==Cursor.NE_RESIZE;
            if(resizing!=Cursor.N_RESIZE && resizing!=Cursor.S_RESIZE){
                double w=Math.max(stage.getMinWidth(),width+(west?-dx:dx));
                stage.setWidth(w);if(west)stage.setX(left+width-w);
            }
            if(resizing!=Cursor.W_RESIZE && resizing!=Cursor.E_RESIZE){
                double h=Math.max(stage.getMinHeight(),height+(north?-dy:dy));
                stage.setHeight(h);if(north)stage.setY(top+height-h);
            }
            e.consume();
        });
        addEventFilter(MouseEvent.MOUSE_RELEASED,e->{if(resizing!=null){resizing=null;e.consume();}});
    }
}
