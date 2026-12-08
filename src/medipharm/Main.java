package medipharm;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import medipharm.config.Database;
import medipharm.util.AppLogger;
import medipharm.services.PharmacyBrandingService;

import java.io.InputStream;

public class Main extends Application {
    @Override
    public void start(Stage stage) throws Exception {
        AppLogger.installUncaughtExceptionHandlers();
        Database.initialize();
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/Login.fxml"));
        Scene scene = new Scene(loader.load(), 900, 600);
        try {
            stage.setTitle(PharmacyBrandingService.getBranding().pharmacyName());
        } catch (Exception brandingError) {
            AppLogger.error("Load pharmacy name for application title", brandingError);
            stage.setTitle("MEDIPHARM");
        }

        // Keep the MEDIPHARM identity on the window and Windows taskbar.
        try {
            Image configuredLogo = PharmacyBrandingService.loadLogoImage();
            if (configuredLogo != null) stage.getIcons().add(configuredLogo);
            else try (InputStream icon = getClass().getResourceAsStream("/assets/medipharm-icon.png")) {
                if (icon != null) stage.getIcons().add(new Image(icon));
            }
        } catch (Exception brandingError) {
            AppLogger.error("Load configured pharmacy window icon", brandingError);
        }

        stage.setScene(scene);
        stage.setMinWidth(900);
        stage.setMinHeight(600);
        stage.show();
        // Start in a real maximized state; do not simulate maximization with fixed scene dimensions.
        stage.setMaximized(true);
    }

    @Override
    public void stop() {
        try {
            Database.checkpoint();
        } catch (Exception error) {
            AppLogger.error("Checkpoint SQLite database during shutdown", error);
        }
    }

    public static void main(String[] args) {
        AppLogger.installUncaughtExceptionHandlers();
        try {
            launch(args);
        } catch (RuntimeException | Error error) {
            AppLogger.error("Application startup", error);
            throw error;
        }
    }
}
