package ru.geolink.desktop;

import javafx.animation.Interpolator;
import javafx.animation.Transition;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

/** Startup layer inside the real window, so its final position follows the sidebar layout. */
final class StartupView extends StackPane {
    private static final double FLIGHT_START_MS = 1250;
    private static final double FLIGHT_END_MS = 2710;
    private static final double LENGTH_MS = FLIGHT_END_MS + 60;
    private static final Interpolator SOFT = Interpolator.SPLINE(.32,0,.26,1);
    private final HBox destination;
    private final Pane layer = new Pane();
    private final Region backdrop = new Region();
    private StartupMap map;
    private final SimpleDoubleProperty shine = new SimpleDoubleProperty(-40);
    private final HBox logo = Motion.brand(shine);
    private Transition animation;
    private boolean finished;

    StartupView(Node workspace, HBox destination) {
        super(workspace);
        this.destination = destination;
        if (!Motion.enabled) { finished = true; return; }

        layer.setId("startup-splash");
        layer.setPickOnBounds(true);
        backdrop.getStyleClass().add("startup-backdrop");
        backdrop.prefWidthProperty().bind(layer.widthProperty());
        backdrop.prefHeightProperty().bind(layer.heightProperty());
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(layer.widthProperty());
        clip.heightProperty().bind(layer.heightProperty());
        layer.setClip(clip);
        map = new StartupMap();
        logo.setId("startup-wordmark");
        logo.setManaged(false);
        logo.setOpacity(0);
        map.setOpacity(0);
        destination.setOpacity(0);
        layer.getChildren().addAll(backdrop, map, logo);
        getChildren().add(layer);
        layer.addEventHandler(MouseEvent.MOUSE_CLICKED, e -> { finish(); e.consume(); });
        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (!finished) { finish(); e.consume(); }
        });
    }

    void play() {
        if (finished || animation != null) return;
        applyCss();
        layout();
        logo.autosize();
        logo.layout();
        render(0);
        animation = new Transition() {
            { setCycleDuration(Duration.millis(LENGTH_MS)); setInterpolator(Interpolator.LINEAR); }
            @Override protected void interpolate(double fraction) { render(fraction * LENGTH_MS); }
        };
        animation.setOnFinished(e -> finish());
        animation.playFromStart();
    }

    private void render(double ms) {
        double arrive = phase(ms, 180, 680, SOFT);
        double sweep = phase(ms, 785, 1340, Interpolator.EASE_BOTH);
        double flight = phase(ms, FLIGHT_START_MS, FLIGHT_END_MS, Interpolator.LINEAR);
        // A damped spring in closed form stays in sync even if the UI drops a frame.
        double release = 1 - Math.exp(-flight / .12);
        double t = flight - .12 * release;
        double damping = 8, frequency = 5.65;
        double decay = Math.exp(-damping * t);
        double sine = Math.sin(frequency * t);
        // Taper the last subpixel of spring displacement to the live sidebar position.
        double tail = 1 - phase(flight, .78, 1, Interpolator.EASE_BOTH);
        double travel = 1 - tail * decay * (Math.cos(frequency * t) + damping / frequency * sine);
        double momentum = tail * release * decay * (frequency + damping * damping / frequency) * sine;
        double reveal = phase(ms, 1370, 2280, SOFT);

        shine.set(-40 + 175 * sweep);
        logo.setOpacity(arrive);
        Region dot = (Region)logo.getChildren().getFirst();
        double offset = logo.getWidth()/2 - dot.getLayoutX() - dot.getWidth()/2;
        double unit = Math.min(layer.getWidth()/1100,layer.getHeight()/640);
        double centered = 128 * unit / Math.max(1,offset);
        double scale = centered * (.93 + .07 * arrive) * (1 - travel) + travel;
        logo.setScaleX(scale * (1 + .009 * momentum));
        logo.setScaleY(scale * (1 - .006 * momentum));
        logo.setRotate(-1.1 * momentum);

        // Measure the live destination, including after maximize or session restoration.
        Point2D dock = layer.sceneToLocal(destination.localToScene(
                destination.getWidth() / 2, destination.getHeight() / 2));
        double x = layer.getWidth() / 2, y = layer.getHeight() / 2;
        double cx = x + (dock.getX() - x) * travel;
        double cy = y + (dock.getY() - y) * travel + (1 - arrive) * 7
                - Math.sin(Math.PI * travel) * Math.min(30, y * .08);
        logo.relocate(cx - logo.getWidth() / 2, cy - logo.getHeight() / 2);

        double entrance = phase(ms, 0, 380, SOFT);
        map.draw(layer.getWidth(), layer.getHeight(), phase(ms, 40, 855, Interpolator.EASE_BOTH),
                entrance, phase(ms, 815, 1310, SOFT), Math.min(1, travel),
                entrance * (1 - phase(ms, 1220, 1770, SOFT)));
        backdrop.setOpacity(1 - reveal);
    }

    void finish() {
        if (finished) return;
        finished = true;
        if (animation != null) { animation.stop(); animation = null; }
        destination.setOpacity(1);
        getChildren().remove(layer);
    }

    private static double phase(double time, double start, double end, Interpolator curve) {
        return curve.interpolate(0.0, 1.0, Math.clamp((time - start) / (end - start), 0, 1));
    }
}
