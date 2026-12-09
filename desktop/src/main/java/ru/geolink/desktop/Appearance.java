package ru.geolink.desktop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;

final class Appearance {
    private static final String NIGHT_CSS = Appearance.class.getResource("/night.css").toExternalForm();
    private final Path setting = Path.of(System.getProperty("user.home"), ".geolink", "appearance");
    private boolean night = load();
    final DoubleProperty nightAmount = new SimpleDoubleProperty(night ? 1 : 0);
    private final Timeline transition = new Timeline();

    boolean night() { return night; }

    private boolean load() {
        try { return Files.readString(setting).strip().equals("night"); }
        catch (IOException | SecurityException unavailable) { return false; }
    }

    private void save() {
        try {
            Files.createDirectories(setting.getParent());
            Path temp = Files.createTempFile(setting.getParent(), "appearance-", ".tmp");
            try {
                Files.writeString(temp, night ? "night" : "day");
                try { Files.move(temp, setting, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
                catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                    Files.move(temp, setting, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally { Files.deleteIfExists(temp); }
        } catch (IOException | SecurityException unavailable) {
            System.getLogger("GeoLink").log(System.Logger.Level.WARNING, "Не удалось сохранить тему", unavailable);
        }
    }

    static void apply(Parent root, boolean dark) {
        var sheets = root.getStylesheets();
        if (!dark) sheets.remove(NIGHT_CSS);
        else if (!sheets.contains(NIGHT_CSS)) sheets.add(NIGHT_CSS);
    }

    static void styleOwned(Parent pane, javafx.stage.Window owner) {
        pane.getStylesheets().add(Workspace.css());
        apply(pane, owner.getScene().getRoot().getStylesheets().contains(NIGHT_CSS));
    }

    Button switchButton(Consumer<Boolean> repaint) {
        var sun = symbol("theme-sun", "M12 7a5 5 0 1 0 0 10a5 5 0 1 0 0-10z "
                + "M12 1.5v2 M12 20.5v2 M1.5 12h2 M20.5 12h2 "
                + "M4.6 4.6l1.5 1.5 M17.9 17.9l1.5 1.5 M4.6 19.4l1.5-1.5 M17.9 6.1l1.5-1.5");
        var moon = symbol("theme-moon", "M20.5 15.6A9.1 9.1 0 0 1 8.4 3.5a9.2 9.2 0 1 0 12.1 12.1Z");
        sun.opacityProperty().bind(nightAmount.negate().add(1));
        sun.rotateProperty().bind(nightAmount.multiply(38));
        sun.translateYProperty().bind(nightAmount.multiply(4));
        sun.scaleXProperty().bind(nightAmount.multiply(-.28).add(1));
        sun.scaleYProperty().bind(sun.scaleXProperty());
        moon.opacityProperty().bind(nightAmount);
        moon.translateYProperty().bind(nightAmount.multiply(-4).add(4));
        moon.rotateProperty().bind(nightAmount.multiply(38).subtract(38));
        moon.scaleXProperty().bind(nightAmount.multiply(.28).add(.72));
        moon.scaleYProperty().bind(moon.scaleXProperty());
        var symbols = new StackPane(sun, moon);
        symbols.setMouseTransparent(true);
        var button = new Button();
        button.setId("theme-switch");
        button.getStyleClass().add("theme-switch");
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setGraphic(symbols);
        button.setTooltip(new Tooltip());
        describe(button);
        button.setOnAction(event -> {
            night = !night;
            double current = nightAmount.get();
            transition.stop();
            nightAmount.set(current);
            repaint.accept(night);
            describe(button);
            double target = night ? 1 : 0;
            if (Motion.enabled) {
                transition.getKeyFrames().setAll(
                    new KeyFrame(Duration.ZERO, new KeyValue(nightAmount, nightAmount.get())),
                    new KeyFrame(Duration.millis(390), new KeyValue(nightAmount, target, Motion.EASE)));
                transition.playFromStart();
            } else nightAmount.set(target);
            save();
        });
        return button;
    }

    private void describe(Button b) {
        String action = night ? "Включить светлую тему" : "Включить тёмную тему";
        b.setAccessibleText(action);
        b.getTooltip().setText(action);
    }

    private static SVGPath symbol(String style, String path) {
        var symbol = new SVGPath();
        symbol.getStyleClass().add(style);
        symbol.setContent(path);
        return symbol;
    }
}
