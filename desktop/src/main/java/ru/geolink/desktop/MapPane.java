package ru.geolink.desktop;

import javafx.animation.Interpolator;
import javafx.animation.Transition;
import javafx.util.Duration;
import javafx.geometry.*;
import javafx.scene.canvas.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.input.MouseButton;
import java.util.*;
import java.util.function.*;
import com.fasterxml.jackson.databind.JsonNode;
import javafx.scene.image.Image;

final class MapPane extends StackPane {
    final Atlas atlas = new Atlas();
    private final TileStore tiles = new TileStore();
    private final Canvas canvas = new Canvas();
    private final Label scale = new Label();
    private final Label source = new Label();
    private final BiConsumer<Double, Double> pick;
    private double cx = Atlas.x(36), cy = Atlas.y(49);
    private double downX, downY;
    private boolean dragged;
    private int targetZoom=3;
    private double viewZoom=3;
    private Transition zoomMotion;
    private Point2D marker;
    final PlaceLayer places;
    final Landmarks landmarks=new Landmarks();
    private final ToggleButton sights=new ToggleButton("◆  Достопримечательности");
    private final Button fit=new Button("Все точки");
    boolean moved;
    boolean picking=true;
    MapPane(BiConsumer<Double,Double> pick,Runnable copyright) {
        this(pick,copyright,null,null,null,null,null);
        sights.setSelected(false);sights.setVisible(false);
    }
    MapPane(BiConsumer<Double, Double> pick, Runnable copyright,Consumer<JsonNode> select,Consumer<JsonNode> largePhoto,BiConsumer<FrameRef,Consumer<Image>> thumbnail,BiConsumer<FrameRef,Consumer<Image>> detail,Consumer<Landmarks.Site> openSite) {
        places=select==null?null:new PlaceLayer(this,select,largePhoto,thumbnail,detail);
        sights.setSelected(true);sights.setId("landmark-toggle");sights.getStyleClass().add("sight-toggle");
        sights.setOnAction(e->draw());setAlignment(sights,Pos.BOTTOM_LEFT);setMargin(sights,new Insets(0,0,34,8));
        fit.setOnAction(e->{moved=true;places.fitAll();});
        fit.getStyleClass().add("quiet");fit.setVisible(false);
        setAlignment(fit,Pos.TOP_LEFT);setMargin(fit,new Insets(16));
        this.pick = pick;
        setMinSize(160, 170);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        canvas.widthProperty().addListener(o -> draw());
        canvas.heightProperty().addListener(o -> draw());
        Button plus = new Button("+"), minus = new Button("−");
        plus.setAccessibleText("Увеличить карту"); minus.setAccessibleText("Уменьшить карту");
        plus.setOnAction(e -> zoom(1, getWidth()/2, getHeight()/2));
        minus.setOnAction(e -> zoom(-1, getWidth()/2, getHeight()/2));
        VBox controls = new VBox(4, plus, minus);
        controls.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        for (Button b : List.of(plus, minus)) b.getStyleClass().add("map-button");
        setAlignment(controls, Pos.TOP_RIGHT); setMargin(controls, new Insets(16));
        source.setOnMouseClicked(e -> copyright.run());
        source.getStyleClass().add("map-caption"); scale.getStyleClass().add("map-caption");
        setAlignment(source, Pos.BOTTOM_RIGHT); setMargin(source, new Insets(7));
        setAlignment(scale, Pos.BOTTOM_LEFT); setMargin(scale, new Insets(7));
        getChildren().add(canvas);
        if(places!=null)getChildren().addAll(places,fit);
        getChildren().addAll(controls,sights,scale,source);
        canvas.setOnMousePressed(e -> {
            downX = e.getX(); downY = e.getY(); dragged = false;
        });
        canvas.setOnMouseDragged(e -> {
            if (!e.isPrimaryButtonDown()) return;
            double dx = e.getX() - downX, dy = e.getY() - downY;
            if (Math.hypot(dx,dy) > 4) dragged = true;
            if (dragged) {
                moved=true;cx-=(e.getX()-downX)/world();cy=Math.clamp(cy-(e.getY()-downY)/world(),0,1);
                downX=e.getX();downY=e.getY();draw();
            }
        });
        canvas.setOnMouseReleased(e -> {
            if (e.getButton() != MouseButton.PRIMARY || dragged || !picking) return;
            var site=landmarks.hit(e.getX(),e.getY(),10);
            if(site!=null){moved=true;openSite.accept(site);return;}
            double y = cy + (e.getY() - getHeight()/2)/world();
            if (y < 0 || y > 1) return;
            double lat = Atlas.lat(y), lon = Atlas.lon(cx + (e.getX()-getWidth()/2)/world());
            moved=true;mark(lat, lon); pick.accept(lat, lon);
        });
        addEventFilter(javafx.scene.input.ScrollEvent.SCROLL,e -> {
            if(e.getDeltaY()==0)return;
            var at=sceneToLocal(e.getSceneX(),e.getSceneY());zoom(e.getDeltaY()>0?1:-1,at.getX(),at.getY());e.consume();
        });
    }
    void updatePlaces(JsonNode rows) {
        places.update(rows);fit.setVisible(!rows.isEmpty());
        if(!moved&&!rows.isEmpty()&&getWidth()>100){places.fitAll();moved=true;}
    }
    void clearPlaces(){places.clear();fit.setVisible(false);moved=false;}
    Point2D screen(JsonNode place){
        return screen(place.path("lat").asDouble(),place.path("lon").asDouble());
    }
    private Point2D screen(double lat,double lon){
        return new Point2D(wrappedX(Atlas.x(lon),world()),(Atlas.y(lat)-cy)*world()+getHeight()/2);
    }
    void focusSite(Landmarks.Site site){
        moved=true;sights.setSelected(true);focus(site.lat(),site.lon(),16);
    }
    boolean showPinDetails(){return viewZoom>=6.5;}
    private double world(){return 256*Math.pow(2,viewZoom);}
    private void zoom(int step,double x,double y){
        int next=Math.clamp(targetZoom+step,1,18);
        if(next==targetZoom)return;
        moved=true;stopZoom();targetZoom=next;
        double start=viewZoom;
        if(!Motion.enabled){applyZoom(next,x,y);return;}
        zoomMotion=new Transition(){
            {setCycleDuration(Duration.millis(Math.min(420,235+55*Math.abs(next-start))));setInterpolator(Motion.EASE);}
            @Override protected void interpolate(double fraction){applyZoom(start+(next-start)*fraction,x,y);}
        };
        zoomMotion.play();
    }
    private void stopZoom(){
        if(zoomMotion!=null){zoomMotion.stop();zoomMotion=null;}
    }
    private void applyZoom(double level,double x,double y){
        if(viewZoom==level)return;
        double old=world();viewZoom=level;
        double shift=1/old-1/world();
        cx+=(x-getWidth()/2)*shift;
        cy=Math.clamp(cy+(y-getHeight()/2)*shift,0,1);
        draw();
    }
    void focus(double lat,double lon,int level){
        stopZoom();targetZoom=level;viewZoom=level;cx=Atlas.x(lon);cy=Atlas.y(lat);draw();
    }
    void mark(double lat,double lon) { marker = new Point2D(Atlas.x(lon),Atlas.y(lat)); draw(); }
    void clearMark() { marker = null; draw(); }
    void setNight(boolean night) {
        tiles.night = night;
        draw();
    }
    void close() {stopZoom();tiles.close();}
    private void draw() {
        double w=getWidth(), h=getHeight(), size=world(), left=cx*size-w/2, top=cy*size-h/2;
        if (w <= 0 || h <= 0) return;
        int zoom=(int)Math.round(viewZoom);
        if(places!=null)places.requestLayout();
        GraphicsContext g=canvas.getGraphicsContext2D();
        g.setFill(Color.web(tiles.night ? "#25242e" : "#c9e8ef")); g.fillRect(0,0,w,h);
        int first=(int)Math.floor(left/size), last=(int)Math.floor((left+w)/size);
        g.setFill(Color.web(tiles.night ? "#3c3039" : "#faf5f1")); g.setStroke(Color.web(tiles.night ? "#65505b" : "#d3c9ca")); g.setLineWidth(.8);
        for (int wrap=first;wrap<=last;wrap++) {
            for (var ring:atlas.land) {
                g.beginPath(); boolean start=true;
                for (var p:ring) {
                    double x=(wrap+p.getX())*size-left, y=p.getY()*size-top;
                    if(start) {g.moveTo(x,y); start=false;} else g.lineTo(x,y);
                }
                g.closePath(); g.fill(); g.stroke();
            }
        }
        g.setStroke(Color.web(tiles.night ? "#ddb5c6" : "#719ba9",.09));
        for(double x=-Math.floorMod((long)left,128);x<w;x+=128) g.strokeLine(x,0,x,h);
        for(double y=-Math.floorMod((long)top,128);y<h;y+=128) g.strokeLine(0,y,w,y);
        if (zoom>=5) drawTiles(g,left,top,w,h,zoom,size/(1<<zoom));
        else {
            tiles.viewport(Set.of());
            g.setStroke(Color.web(tiles.night ? "#8f687b" : "#c6b6c2",.65)); g.setLineWidth(.8);
            for (int wrap=first;wrap<=last;wrap++) {
                for (var line:atlas.borders) {
                    g.beginPath(); boolean start=true;
                    for(var point:line) {
                        double x=(wrap+point.getX())*size-left, y=point.getY()*size-top;
                        if(start) { g.moveTo(x,y); start=false; } else g.lineTo(x,y);
                    }
                    g.stroke();
                }
            }
            var used = new ArrayList<Rectangle2D>();
            g.setFont(Font.font("Segoe UI",12));
            for(var city:atlas.cities) {
                double x=wrappedX(Atlas.x(city.lon()),size), y=Atlas.y(city.lat())*size-top;
                if(x<0||x>w||y<0||y>h||city.name()==null) continue;
                var box=new Rectangle2D(x-4,y-13,city.name().length()*7.5+14,20);
                if (used.stream().anyMatch(box::intersects)) continue;
                used.add(box); g.setFill(Color.web(tiles.night ? "#eee0e8" : "#65546b")); g.fillOval(x-2,y-2,4,4);
                g.fillText(city.name(),x+6,y+4);
            }
        }
        landmarks.paint(g,w,h,zoom,sights.isSelected(),this::screen);
        if(marker!=null) {
            double x=wrappedX(marker.getX(),size), y=marker.getY()*size-top;
            g.setFill(Color.web("#ee6991",.26)); g.fillOval(x-15,y-15,30,30);
            g.setFill(Color.web("#bd456e")); g.fillOval(x-7,y-7,14,14);
            g.setFill(Color.web("#fff6fa")); g.fillOval(x-3,y-3,6,6);
        }
        source.setText(zoom>=5 ? "© OpenStreetMap   ·   Natural Earth" : "Natural Earth");
        scale.setText("z" + zoom + (zoom>=5 && tiles.failed() ? "   ·   Детальная карта недоступна" : ""));
    }
    void flyTo(double lat,double lon,Runnable arrived) {
        stopZoom();
        double x=cx,y=cy,z=viewZoom;
        double dx=Atlas.x(lon)-x;
        double shortest=dx-Math.rint(dx), dy=Atlas.y(lat)-y;
        if(!Motion.enabled){focus(lat,lon,4);mark(lat,lon);arrived.run();return;}
        targetZoom=4;
        zoomMotion=new Transition(){
            {setCycleDuration(Duration.millis(900));setInterpolator(Interpolator.EASE_BOTH);}
            protected void interpolate(double t){
                cx=x+shortest*t;cy=y+dy*t;viewZoom=Math.max(1,z+(4-z)*t-Math.sin(Math.PI*t)*.65);draw();
            }
        };
        zoomMotion.setOnFinished(e->{mark(lat,lon);arrived.run();});
        zoomMotion.play();
    }
    private double wrappedX(double x,double size) {
        double dx=x-cx; return (dx-Math.rint(dx))*size+getWidth()/2;
    }
    private void drawTiles(GraphicsContext g,double left,double top,double w,double h,int zoom,double side) {
        int n=1<<zoom;
        Set<String> keys = new HashSet<>();
        for(int x=(int)Math.floor(left/side);x<=Math.floor((left+w)/side);x++) {
            for(int y=Math.max(0,(int)Math.floor(top/side));y<=Math.min(n-1,Math.floor((top+h)/side));y++) {
                int column=Math.floorMod(x,n);
                String key=zoom+"/"+column+"/"+y;
                keys.add(key);
                var image=tiles.get(key,this::draw);
                double dx=Math.rint(x*side-left),dy=Math.rint(y*side-top);
                double width=Math.rint((x+1)*side-left)-dx,height=Math.rint((y+1)*side-top)-dy;
                if(image!=null)g.drawImage(image,dx,dy,width,height);
                else drawCachedArea(g,zoom,column,y,dx,dy,width,height);
            }
        }
        tiles.viewport(keys);
    }
    private void drawCachedArea(GraphicsContext g,int level,int x,int y,double dx,double dy,double w,double h){
        // Reuse already visible imagery while tiles for the new level arrive.
        for(int parent=level-1;parent>=5;parent--){
            int factor=1<<(level-parent);
            Image image=tiles.cached(parent,x/factor,y/factor);
            if(image!=null){
                double part=256.0/factor;
                g.drawImage(image,(x%factor)*part,(y%factor)*part,part,part,dx,dy,w,h);break;
            }
        }
        if(level>=18)return;
        for(int j=0;j<2;j++)for(int i=0;i<2;i++){
            Image child=tiles.cached(level+1,2*x+i,2*y+j);
            if(child!=null)g.drawImage(child,dx+i*w/2,dy+j*h/2,w/2,h/2);
        }
    }
}
