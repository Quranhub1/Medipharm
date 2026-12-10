package medipharm;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import medipharm.config.Database;
import medipharm.util.AppLogger;
import medipharm.services.PharmacyBrandingService;

import java.nio.file.Path;

public class Main extends Application {
    @Override
    public void start(Stage stage) throws Exception {
        AppLogger.installUncaughtExceptionHandlers();

        try {
            Database.initialize();
        } catch (Exception startupFailure) {
            AppLogger.error("Initialize MEDIPHARM encrypted database", startupFailure);
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.initOwner(stage);
            alert.setTitle("MEDIPHARM startup failed");
            alert.setHeaderText("MEDIPHARM could not initialize its secure database.");
            String detail = startupFailure.getMessage();
            if (detail == null || detail.isBlank()) detail = startupFailure.getClass().getSimpleName();
            Path logDirectory = Database.getDataDirectory().resolve("logs");
            alert.setContentText(detail + System.lineSeparator() + System.lineSeparator()
                    + "Your existing database has not been intentionally deleted or reset."
                    + System.lineSeparator() + "Diagnostic logs: " + logDirectory);
            alert.showAndWait();
            Platform.exit();
            return;
        }

        FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/Login.fxml"));
        Scene scene = new Scene(loader.load(), 900, 600);
        try {
            stage.setTitle(PharmacyBrandingService.getBranding().pharmacyName());
        } catch (Exception brandingError) {
            AppLogger.error("Load pharmacy name for application title", brandingError);
            stage.setTitle("MEDIPHARM");
        }

        try {
            var iconUrl = Main.class.getResource("/assets/medipharm-icon.png");
            Image applicationIcon = iconUrl == null
                    ? null
                    // Load synchronously before showing the Stage. With background loading,
                    // Windows may create the taskbar button before the icon pixels are ready.
                    : new Image(iconUrl.toExternalForm(), false);
            if (applicationIcon != null && !applicationIcon.isError()
                    && applicationIcon.getWidth() > 0 && applicationIcon.getHeight() > 0) {
                stage.getIcons().setAll(applicationIcon);
            } else {
                AppLogger.error("MEDIPHARM application icon resource is missing or invalid",
                        applicationIcon == null ? new IllegalStateException("Icon resource not found")
                                : applicationIcon.getException());
                Image configuredLogo = PharmacyBrandingService.loadLogoImage();
                if (configuredLogo != null && !configuredLogo.isError()) {
                    stage.getIcons().setAll(configuredLogo);
                }
            }
        } catch (Exception brandingError) {
            AppLogger.error("Load Medipharm application window icon", brandingError);
        }

        stage.setScene(scene);
        stage.setMinWidth(900);
        stage.setMinHeight(600);
        stage.show();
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
