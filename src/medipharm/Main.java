package medipharm;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import medipharm.config.Database;

import java.io.InputStream;

public class Main extends Application {
    @Override
    public void start(Stage stage) throws Exception {
        Database.initialize();
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/Login.fxml"));
        Scene scene = new Scene(loader.load(), 900, 600);
        stage.setTitle("Medipharm - Pharmacy Management System");

        // Keep the MEDIPHARM identity on the window and Windows taskbar.
        try (InputStream icon = getClass().getResourceAsStream("/assets/medipharm-icon.png")) {
            if (icon != null) {
                stage.getIcons().add(new Image(icon));
            }
        }

        stage.setScene(scene);
        stage.setMinWidth(900);
        stage.setMinHeight(600);
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
