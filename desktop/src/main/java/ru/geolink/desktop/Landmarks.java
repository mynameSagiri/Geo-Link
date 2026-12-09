package ru.geolink.desktop;

import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.geometry.Point2D;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import java.util.*;
import java.io.*;
import java.util.function.BiFunction;

final class Landmarks {
    record Site(String name,String city,String kind,double lat,double lon,String source) {}
    private record Mark(Site site,Point2D center){}
    final List<Site> sites;
    private final List<Mark> visible=new ArrayList<>();
    Landmarks() {
        try(var in=Landmarks.class.getResourceAsStream("/landmarks.json")){
            sites=List.of(new ObjectMapper().readValue(in,Site[].class));
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    void paint(GraphicsContext g,double width,double height,int zoom,boolean enabled,BiFunction<Double,Double,Point2D> project){
        visible.clear();
        if(!enabled)return;
        g.setFont(Font.font("Segoe UI",12));
        for(Site site:sites){
            Point2D point=project.apply(site.lat(),site.lon());
            double x=point.getX(),y=point.getY();
            if(x<0||x>width||y<0||y>height||hit(x,y,17)!=null)continue;
            visible.add(new Mark(site,point));
            g.setFill(Color.web("#fff3d5"));g.fillOval(x-8,y-8,16,16);
            g.setStroke(Color.web("#c89345"));g.setLineWidth(1.4);g.strokeOval(x-8,y-8,16,16);
            g.setFill(Color.web("#9c661a"));g.fillPolygon(new double[]{x,x+4,x,x-4},new double[]{y-5,y,y+5,y},4);
            if(zoom>=14){
                g.setLineWidth(3);g.setStroke(Color.web("#fff8e9"));g.strokeText(site.name(),x+12,y+4);
                g.fillText(site.name(),x+12,y+4);
            }
        }
    }
    Site hit(double x,double y,double radius){
        for(var mark:visible) if(mark.center().distance(x,y)<=radius)return mark.site();
        return null;
    }
}
