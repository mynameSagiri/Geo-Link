package ru.geolink.desktop;

import javafx.geometry.Point2D;
import javafx.scene.Group;
import javafx.scene.shape.*;
import javafx.scene.transform.Scale;

/** Vector artwork for the launch sequence, drawn in coordinates relative to the wordmark. */
final class StartupMap extends Group {
    private final Group terrain = new Group();
    private final Scale scale = new Scale();
    private final Circle light = new Circle(4.5);
    private final Circle halo = new Circle(11);
    private final Circle arrival = new Circle();
    private final Polyline ink = new Polyline();
    private final Circle[] stops = new Circle[3];
    private final double[] distances = new double[97];
    private final Point2D[] route = new Point2D[distances.length];

    StartupMap() {
        setManaged(false);
        setMouseTransparent(true);
        getTransforms().add(scale);
        var grid = new Path();
        for (int x = -960; x <= 960; x += 72)
            grid.getElements().addAll(new MoveTo(x,-520),new LineTo(x,520));
        for (int y = -504; y <= 504; y += 72)
            grid.getElements().addAll(new MoveTo(-980,y),new LineTo(980,y));
        grid.getStyleClass().add("launch-grid");
        var ticks = new Path();
        for (int x = -864; x <= 864; x += 144) {
            for (int y = -432; y <= 432; y += 144) {
                ticks.getElements().addAll(new MoveTo(x-2,y),new LineTo(x+2,y),
                        new MoveTo(x,y-2),new LineTo(x,y+2));
            }
        }
        ticks.getStyleClass().add("launch-crossings");
        terrain.getChildren().addAll(grid, ticks);
        contours(-585, 305, 204, 115, .7);
        contours(550, -320, 188, 128, 2.7);

        var guide = new Polyline();
        var start = new Point2D(399,-142);
        var bend = new Point2D(148,106);
        var end = new Point2D(-128,0);
        var right = new Point2D(264,-170);
        var elbow = new Point2D(314,79);
        var lower = new Point2D(-12,143);
        var turn = new Point2D(-134,118);
        for (int i=0; i<route.length; i++) {
            double t = i / 48.0;
            Point2D p = t <= 1 ? cubic(start,right,elbow,bend,t) : cubic(bend,lower,turn,end,t-1);
            route[i] = p;
            if (i>0) distances[i] = distances[i-1] + p.distance(route[i-1]);
            guide.getPoints().addAll(p.getX(),p.getY());
        }
        ink.getPoints().setAll(guide.getPoints());
        guide.getStyleClass().add("launch-guide");
        ink.getStyleClass().add("launch-route");
        ink.setStrokeLineCap(StrokeLineCap.ROUND);
        ink.setStrokeLineJoin(StrokeLineJoin.ROUND);
        double length = distances[distances.length-1];
        ink.getStrokeDashArray().setAll(length,length+2);
        getChildren().addAll(terrain,guide,ink);
        for (int i=0;i<stops.length;i++) {
            Point2D p=route[i*34];
            stops[i]=new Circle(p.getX(),p.getY(),4);
            stops[i].getStyleClass().add("launch-waypoint");
            getChildren().add(stops[i]);
        }
        light.getStyleClass().add("launch-traveller");
        halo.getStyleClass().add("launch-halo");
        arrival.getStyleClass().add("launch-arrival");
        arrival.setCenterX(end.getX()); arrival.setCenterY(end.getY());
        getChildren().addAll(arrival, halo, light);
    }

    private void contours(double cx,double cy,double rx,double ry,double seed) {
        for (int band=0;band<12;band++) {
            var line=new Polyline();
            for (int step=0;step<=96;step++) {
                double angle=2*Math.PI*step/96;
                double shape=1+.15*Math.sin(3*angle+seed)+.075*Math.cos(5*angle-seed);
                double x=(rx+band*15)*shape*Math.cos(angle);
                double y=(ry+band*11)*shape*Math.sin(angle);
                line.getPoints().addAll(cx+x+.38*y,cy+y-.14*x);
            }
            line.getStyleClass().add(band%4==0?"launch-contour-major":"launch-contour");
            terrain.getChildren().add(line);
        }
    }

    private static Point2D cubic(Point2D a,Point2D b,Point2D c,Point2D d,double t) {
        double s=1-t;
        return a.multiply(s*s*s).add(b.multiply(3*s*s*t)).add(c.multiply(3*s*t*t)).add(d.multiply(t*t*t));
    }

    void draw(double width,double height,double progress,double entrance,double burst,double departure,double visibility) {
        double unit=Math.min(width/1100,height/640);
        double zoom=unit*(1+.035*(1-entrance)+.075*departure);
        setLayoutX(width/2); setLayoutY(height/2);
        scale.setX(zoom); scale.setY(zoom);
        terrain.setTranslateX(12*(1-entrance)-13*departure);
        terrain.setTranslateY(-8*(1-entrance)+7*departure);
        setOpacity(visibility);
        double length=distances[distances.length-1];
        double travelled=length*progress;
        ink.setStrokeDashOffset(length-travelled);
        int i=java.util.Arrays.binarySearch(distances,travelled);
        if(i<0)i=-i-1;
        i=Math.clamp(i,1,distances.length-1);
        double fraction=(travelled-distances[i-1])/(distances[i]-distances[i-1]);
        Point2D position=route[i-1].multiply(1-fraction).add(route[i].multiply(fraction));
        light.setCenterX(position.getX());light.setCenterY(position.getY());
        halo.setCenterX(position.getX());halo.setCenterY(position.getY());
        light.setOpacity(1-burst); halo.setOpacity(.75*(1-burst));
        for (int n=0;n<stops.length;n++) {
            double hit=Math.clamp((travelled-distances[n*34])/25,0,1);
            stops[n].setOpacity(.22+.78*hit);
            stops[n].setRadius(3.5+1.6*Math.sin(hit*Math.PI));
        }
        arrival.setRadius(6+47*burst);
        arrival.setOpacity(Math.sin(Math.PI*burst)*.8);
    }
}
