package com.filepilot;

import com.filepilot.config.AppContext;
import com.filepilot.config.ThemeManager;
import com.filepilot.controllers.MainController;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;

/**
 * Primary JavaFX Application for FilePilot Pro.
 */
public class App extends Application {

    private static final Logger LOG = LoggerFactory.getLogger(App.class);
    private AppContext appContext;
    private MainController mainController;

    @Override
    public void start(Stage primaryStage) throws Exception {
        LOG.info("Starting FilePilot Pro...");
        appContext = new AppContext();

        FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/MainWindow.fxml"));
        Parent root = loader.load();
        mainController = loader.getController();
        mainController.init(appContext);

        Scene scene = new Scene(root, 1400, 860);
        ThemeManager.applyTheme(scene, appContext.getAppConfig());

        primaryStage.setTitle("FilePilot Pro — Advanced Windows File Manager");
        try (InputStream iconStream = getClass().getResourceAsStream("/icons/filepilot.png")) {
            if (iconStream != null) {
                primaryStage.getIcons().add(new Image(iconStream));
            }
        }
        primaryStage.setMinWidth(960);
        primaryStage.setMinHeight(620);
        primaryStage.setScene(scene);
        primaryStage.setOnCloseRequest(e -> shutdown());
        primaryStage.show();
    }

    @Override
    public void stop() {
        shutdown();
    }

    private void shutdown() {
        if (mainController != null) {
            mainController.shutdown();
        }
        if (appContext != null) {
            appContext.shutdown();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
