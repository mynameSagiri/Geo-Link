package ru.geolink.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.animation.*;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.layout.*;
import javafx.scene.shape.*;
import javafx.util.Duration;
import java.util.*;
import java.util.function.*;
import static ru.geolink.desktop.Ui.*;

final class PlaceLayer extends Pane {
    private final MapPane map;
    private final Consumer<JsonNode> select;
    private final Consumer<JsonNode> enlarge;
    private final BiConsumer<FrameRef,Consumer<Image>> thumbnail;
    private final Map<Long,Pin> pins=new LinkedHashMap<>();
    private final BiConsumer<FrameRef,Consumer<Image>> detail;
    private final ImageView enlarged=new ImageView();
    private final StackPane preview=new StackPane(enlarged);
    private final Motion.Visibility previewFade=new Motion.Visibility(preview,()->enlarged.setImage(null));
    private final PauseTransition dwell=new PauseTransition(Duration.millis(160));
    private Pin hovered;
    BiConsumer<Long,Integer> frameChanged=(id,index)->{};
    int frameIndex(long id){var pin=pins.get(id);return pin==null?0:pin.index;}
    void selectFrame(long id,int index){var pin=pins.get(id);if(pin!=null)pin.selectFrame(index);}
    private final Pane flights=new Pane();
    private final List<Timeline> active=new ArrayList<>();
    private long anchor=-1;

    PlaceLayer(MapPane map,Consumer<JsonNode> select,Consumer<JsonNode> enlarge,BiConsumer<FrameRef,Consumer<Image>> thumbnail,BiConsumer<FrameRef,Consumer<Image>> detail) {
        this.detail=detail;
        enlarged.setPreserveRatio(true);preview.setId("hover-photo");preview.setManaged(false);
        preview.setMouseTransparent(true);preview.setVisible(false);preview.getStyleClass().add("hover-photo");
        this.map=map;this.select=select;this.enlarge=enlarge;this.thumbnail=thumbnail;
        setPickOnBounds(false);
        flights.setManaged(false);flights.setMouseTransparent(true);
        var clip=new Rectangle();clip.widthProperty().bind(widthProperty());clip.heightProperty().bind(heightProperty());setClip(clip);
        getChildren().addAll(flights,preview);
    }
    final class Pin {
        JsonNode place;
        final VBox box=new VBox(2);
        final Button name=new Button();
        final Line stem=new Line();
        final StackPane target=new StackPane();
        final ImageView image=new ImageView();
        final StackPane strip=new StackPane();
        final Motion.Visibility details=new Motion.Visibility(box,()->image.setImage(null));
        final Button prev,next;
        List<FrameRef> frames=List.of();
        int index;
        boolean loading;
        long retryAt;
        Pin(JsonNode data) {
            place=data;long id=data.path("id").asLong();
            box.setManaged(false);box.setAlignment(Pos.BOTTOM_CENTER);box.setPickOnBounds(false);
            stem.setManaged(false);stem.setMouseTransparent(true);stem.getStyleClass().add("pin-stem");
            stem.opacityProperty().bind(box.opacityProperty());stem.visibleProperty().bind(box.visibleProperty());
            var dot=new Circle(4.5);dot.getStyleClass().add("pin-dot");
            target.setManaged(false);target.setPickOnBounds(true);target.getChildren().add(dot);
            target.setId("pin-target-"+id);target.setCursor(javafx.scene.Cursor.HAND);
            target.setOnMouseClicked(e->{if(e.getButton()==javafx.scene.input.MouseButton.PRIMARY){select.accept(place);e.consume();}});
            name.setId("pin-"+id);name.setMnemonicParsing(false);name.setMaxWidth(114);
            name.getStyleClass().add("pin-name");name.setText("◆  @"+data.path("owner").asText());
            name.setAccessibleText(data.path("title").asText()+" — "+name.getText());
            name.setTooltip(new Tooltip(data.path("title").asText()));
            name.setOnAction(e->select.accept(place));
            image.setFitWidth(86);image.setFitHeight(52);image.setPreserveRatio(true);
            var photo=new Button();photo.setId("photo-pin-"+id);photo.getStyleClass().add("pin-photo");
            photo.setMinSize(88,54);photo.setGraphic(image);photo.setAccessibleText("Открыть фотографию места");
            photo.setOnAction(e->{hidePreview();select.accept(place);enlarge.accept(place);});
            prev=PhotoCarousel.arrow(false,()->step(-1));next=PhotoCarousel.arrow(true,()->step(1));
            prev.getStyleClass().add("pin-arrow");next.getStyleClass().add("pin-arrow");
            StackPane.setAlignment(prev,Pos.CENTER_LEFT);StackPane.setAlignment(next,Pos.CENTER_RIGHT);
            strip.getChildren().addAll(photo,prev,next);
            strip.setOnMouseEntered(e->hover(this));strip.setOnMouseExited(e->{if(hovered==this)hidePreview();});
            box.getChildren().addAll(strip,name);sync(data);
        }
        void sync(JsonNode data){
            place=data;frames=FrameRef.list(data);
            strip.setVisible(!frames.isEmpty());strip.setManaged(!frames.isEmpty());
            for(var b:List.of(prev,next)){b.setVisible(frames.size()>1);b.setManaged(frames.size()>1);}
        }
        void step(int delta){if(frames.size()>1)selectFrame(Math.floorMod(index+delta,frames.size()));}
        void selectFrame(int frame){
            if(frame==index||frame<0||frame>=frames.size())return;
            index=frame;image.setImage(null);loading=false;retryAt=0;load();
            if(hovered==this)hover(this);
            frameChanged.accept(place.path("id").asLong(),index);
        }
        void load() {
            if(!map.showPinDetails()||!box.isVisible()||!place.path("photo").asBoolean()||loading||image.getImage()!=null||System.currentTimeMillis()<retryAt)return;
            loading=true;
            var key=frames.get(index);
            thumbnail.accept(key,result->{
                if(!frames.get(index).equals(key))return;
                loading=false;
                if(!map.showPinDetails()||!box.isVisible())return;
                if(result!=null){image.setImage(result);Motion.reveal(image,0,2);}
                else retryAt=System.currentTimeMillis()+12000;
            });
        }
    }
    private void hover(Pin pin){
        hidePreview();hovered=pin;
        dwell.setOnFinished(e->{
            if(hovered!=pin||!pin.box.isVisible())return;
            showPreview(pin,pin.image.getImage());
            var key=pin.frames.get(pin.index);
            detail.accept(key,image->{if(hovered==pin&&pin.frames.get(pin.index).equals(key))showPreview(pin,image);});
        });
        dwell.playFromStart();
    }
    private void showPreview(Pin pin,Image image){
        if(image==null||!pin.box.isVisible())return;
        enlarged.setImage(image);previewFade.set(true,true);preview.toFront();requestLayout();
    }
    private void hidePreview(){dwell.stop();hovered=null;previewFade.set(false,true);}
    private void positionPreview(){
        if(hovered==null||!preview.isVisible())return;
        if(!hovered.box.isVisible()){hidePreview();return;}
        var image=enlarged.getImage();
        double scale=Math.min(Math.min(400,Math.max(1,getWidth()-20))/image.getWidth(),Math.min(290,Math.max(1,getHeight()-20))/image.getHeight());
        double w=image.getWidth()*scale,h=image.getHeight()*scale;
        enlarged.setFitWidth(w);enlarged.setFitHeight(h);
        double x=hovered.box.getLayoutX()+hovered.box.getWidth()+8;
        if(x+w+8>getWidth())x=hovered.box.getLayoutX()-w-16;
        x=Math.clamp(x,4,Math.max(4,getWidth()-w-12));
        double y=Math.clamp(hovered.box.getLayoutY()+(hovered.box.getHeight()-h)/2,4,Math.max(4,getHeight()-h-12));
        preview.resizeRelocate(x,y,w+8,h+8);
    }
    void update(JsonNode rows) {
        Set<Long> keep=new HashSet<>();
        for(var place:rows) {
            long id=place.path("id").asLong();keep.add(id);
            Pin pin=pins.computeIfAbsent(id,key->{
                var p=new Pin(place);getChildren().add(0,p.stem);getChildren().addAll(p.target,p.box);return p;
            });
            pin.sync(place);
        }
        pins.entrySet().removeIf(entry->{
            if(keep.contains(entry.getKey()))return false;
            if(hovered==entry.getValue())hidePreview();
            getChildren().removeAll(entry.getValue().box,entry.getValue().stem,entry.getValue().target);return true;
        });
        flights.toFront();preview.toFront();requestLayout();
    }
    Set<Long> ids(){return pins.keySet();}
    JsonNode place(long id) {Pin p=pins.get(id);return p==null?null:p.place;}
    void clear() {
        hidePreview();previewFade.set(false,false);stopFlight();pins.clear();getChildren().setAll(flights,preview);
    }
    void fitAll() {
        if(pins.isEmpty())return;
        var xs=new ArrayList<Double>();double minY=1,maxY=0;
        for(var p:pins.values()){
            xs.add(Atlas.x(p.place.path("lon").asDouble()));double y=Atlas.y(p.place.path("lat").asDouble());
            minY=Math.min(minY,y);maxY=Math.max(maxY,y);
        }
        Collections.sort(xs);double gap=-1,start=0;
        for(int i=0;i<xs.size();i++){
            double next=i+1<xs.size()?xs.get(i+1):xs.getFirst()+1;
            if(next-xs.get(i)>gap){gap=next-xs.get(i);start=next;}
        }
        double span=1-gap;
        int level=14;
        while(level>1 && (256.0*(1<<level)*span>Math.max(30,getWidth()-160)
                || 256.0*(1<<level)*(maxY-minY)>Math.max(30,getHeight()-160)))level--;
        map.focus(Atlas.lat((minY+maxY)/2),Atlas.lon(start+span/2),level);
    }
    @Override protected void layoutChildren() {
        double w=getWidth(),h=getHeight();
        boolean detailed=map.showPinDetails();
        if(!detailed && hovered!=null)hidePreview();
        var occupied=new ArrayList<Rectangle2D>();
        for(var pin:pins.values()) {
            Point2D pt=map.screen(pin.place);
            boolean visible=pt.getX()>=0&&pt.getX()<=w&&pt.getY()>=0&&pt.getY()<=h;
            boolean showBox=visible && detailed;
            pin.details.set(showBox,visible);
            pin.box.setMouseTransparent(!showBox);pin.target.setVisible(visible);
            if(!visible)continue;
            pin.target.resizeRelocate(pt.getX()-8,pt.getY()-8,16,16);
            if(!pin.box.isVisible())continue;
            pin.load();pin.box.autosize();double bw=pin.box.getWidth(),bh=pin.box.getHeight();
            double x=Math.clamp(pt.getX()-bw/2,0,Math.max(0,w-bw)), y=Math.clamp(pt.getY()-bh-6,0,Math.max(0,h-bh));
            Rectangle2D box=new Rectangle2D(x,y,bw+2,bh+2);
            // Place coincident pins beside one another, retaining a stem to the true coordinate.
            for(int ring=1;ring<=4 && intersects(box,occupied);ring++) {
                boolean found=false;
                for(int dy=-ring;dy<=ring&&!found;dy++)for(int dx=-ring;dx<=ring&&!found;dx++){
                    if(Math.max(Math.abs(dx),Math.abs(dy))!=ring)continue;
                    var candidate=new Rectangle2D(x+dx*(bw+5),y+dy*(bh+5),bw+2,bh+2);
                    if(candidate.getMinX()>=0&&candidate.getMaxX()<=w&&candidate.getMinY()>=0&&candidate.getMaxY()<=h&&!intersects(candidate,occupied)){
                        box=candidate;found=true;
                    }
                }
            }
            occupied.add(box);pin.box.relocate(box.getMinX(),box.getMinY());
            pin.stem.setStartX(pt.getX());pin.stem.setStartY(pt.getY());pin.stem.setEndX(box.getMinX()+bw/2);pin.stem.setEndY(box.getMinY()+bh-2);
        }
        positionPreview();
        JsonNode target=place(anchor);
        if(target!=null){var pt=map.screen(target);flights.relocate(pt.getX(),pt.getY());}
    }
    private boolean intersects(Rectangle2D box,List<Rectangle2D> others){return others.stream().anyMatch(box::intersects);}
    void stopFlight(){active.forEach(Timeline::stop);active.clear();flights.getChildren().clear();anchor=-1;}
    void fly(long id,List<JsonNode> messages) {
        var target=place(id);if(target==null||messages.isEmpty())return;
        if(anchor!=id)stopFlight();anchor=id;
        var origin=map.screen(target);flights.relocate(origin.getX(),origin.getY());
        int i=0;
        for(var message:messages){
            var body=label(message.path("body").asText(),"bubble-body");body.setMaxHeight(62);
            var bubble=column(2,label("@"+message.path("author").asText(),"bubble-author"),body);
            bubble.getStyleClass().add("comment-bubble");bubble.setManaged(false);bubble.setMouseTransparent(true);
            double width=Math.min(168,Math.max(90,getWidth()-12));
            flights.getChildren().add(bubble);bubble.applyCss();double height=bubble.prefHeight(width);bubble.resize(width,height);
            int slot=i%3;
            double dx=(slot==0?-1:slot==1?1:0)*Math.min(150,getWidth()*.27)-width/2;
            double dy=slot==2? -155 : -70;
            if(origin.getY()<height+85)dy=slot==2?115:38;
            dx=Math.clamp(dx,5-origin.getX(),Math.max(5-origin.getX(),getWidth()-width-5-origin.getX()));
            dy=Math.clamp(dy,5-origin.getY(),Math.max(5-origin.getY(),getHeight()-height-5-origin.getY()));
            double startX=-width/2,startY=-height/2;
            bubble.setOpacity(0);bubble.setTranslateX(startX);bubble.setTranslateY(startY);
            Timeline motion=new Timeline(
                frame(0,bubble,0,startX,startY),
                frame(480,bubble,1,dx,dy),
                frame(2650,bubble,1,dx,dy),
                frame(3300,bubble,0,dx+(dx-startX)*.08,dy-9));
            motion.setDelay(Duration.millis(i/3*3400+slot*170));i++;
            active.add(motion);motion.setOnFinished(e->{flights.getChildren().remove(bubble);active.remove(motion);});motion.play();
        }
    }
    private KeyFrame frame(int ms,Region bubble,double opacity,double x,double y){
        return new KeyFrame(Duration.millis(ms),new KeyValue(bubble.opacityProperty(),opacity,Interpolator.EASE_BOTH),
                new KeyValue(bubble.translateXProperty(),x,Interpolator.EASE_OUT),new KeyValue(bubble.translateYProperty(),y,Interpolator.EASE_OUT));
    }
}
