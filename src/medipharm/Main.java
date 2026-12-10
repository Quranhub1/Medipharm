package medipharm;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import medipharm.config.Database;
import medipharm.util.AppLogger;
import medipharm.services.PharmacyBrandingService;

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

        // Use the square application emblem for the window and Windows taskbar.
        // The full wordmark remains on the login screen and in pharmacy branding.
        try {
            var iconUrl = getClass().getResource("/assets/medipharm-icon.png");
            if (iconUrl != null) {
                stage.getIcons().add(new Image(iconUrl.toExternalForm(), true));
            } else {
                Image configuredLogo = PharmacyBrandingService.loadLogoImage();
                if (configuredLogo != null) stage.getIcons().add(configuredLogo);
            }
        } catch (Exception brandingError) {
            AppLogger.error("Load Medipharm application window icon", brandingError);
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
            Database.shutdown();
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
