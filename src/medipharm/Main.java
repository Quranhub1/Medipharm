package medipharm;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;
import medipharm.config.Database;

public class Main extends Application {
    @Override
    public void start(Stage stage) throws Exception {
        Database.initialize();
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/Login.fxml"));
        Scene scene = new Scene(loader.load(), 900, 600);
        stage.setTitle("Medipharm - Pharmacy Management System");
        stage.setScene(scene);
        stage.setMinWidth(900);
        stage.setMinHeight(600);
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
