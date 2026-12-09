package ru.geolink.desktop;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class GeoLinkApp extends Application {
    private Workspace workspace;
    @Override public void start(Stage stage) {
        workspace = new Workspace(stage, () -> getHostServices().showDocument("https://www.openstreetmap.org/copyright"));
        stage.initStyle(javafx.stage.StageStyle.UNDECORATED);
        var startup = new StartupView(workspace.root, workspace.brand);
        var scene = new Scene(new WindowFrame(stage,startup), 1180, 772);
        scene.getStylesheets().add(Workspace.css());
        for (int size : new int[]{32, 256}) {
            var icon = GeoLinkApp.class.getResource("/geolink-" + size + ".png");
            stage.getIcons().add(new javafx.scene.image.Image(icon.toExternalForm()));
        }
        stage.setTitle("GeoLink Desktop");
        stage.setMinWidth(890);
        stage.setMinHeight(575);
        stage.setScene(scene);
        stage.setOnShown(e -> startup.play());
        stage.setOnHidden(e -> startup.finish());
        stage.show();
    }
    @Override public void stop() { if (workspace != null) workspace.close(); }
}
