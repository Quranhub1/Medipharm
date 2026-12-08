package medipharm.controllers;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.stage.FileChooser;
import medipharm.services.PharmacyBrandingService;
import medipharm.config.Database;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import java.io.File;
import java.nio.file.Files;

public class PharmacySettingsController {
    @FXML private TextField pharmacyNameField, mottoField;
    @FXML private ImageView logoPreview;
    @FXML private Label logoPathLabel, statusLabel;
    private byte[] selectedLogoBytes;

    @FXML public void initialize() {
        loadCurrent();
    }

    private void loadCurrent() {
        try {
            var branding = PharmacyBrandingService.getBranding();
            pharmacyNameField.setText(branding.pharmacyName());
            mottoField.setText(branding.motto());
            Image logo = PharmacyBrandingService.loadLogoImage();
            if (logo != null) logoPreview.setImage(logo);
            logoPathLabel.setText(branding.logoBase64().isBlank() ? "No custom logo selected" : "Logo stored in application database");
        } catch (Exception e) {
            AppLogger.error("Load pharmacy identity settings", e);
            statusLabel.setText("Pharmacy settings could not be saved. Please try again.");
        }
    }

    @FXML private void handleChooseLogo() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose pharmacy logo");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Supported logo images", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp", "*.tif", "*.tiff", "*.webp"),
                new FileChooser.ExtensionFilter("PNG images", "*.png"),
                new FileChooser.ExtensionFilter("JPEG images", "*.jpg", "*.jpeg"),
                new FileChooser.ExtensionFilter("GIF images", "*.gif"),
                new FileChooser.ExtensionFilter("BMP images", "*.bmp"),
                new FileChooser.ExtensionFilter("TIFF images", "*.tif", "*.tiff"),
                new FileChooser.ExtensionFilter("WebP images", "*.webp"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        File file = chooser.showOpenDialog(pharmacyNameField.getScene().getWindow());
        if (file == null) return;
        try {
            byte[] sourceBytes = Files.readAllBytes(file.toPath());
            byte[] normalizedPng = PharmacyBrandingService.normalizeLogoImage(sourceBytes);
            Image preview = new Image(new java.io.ByteArrayInputStream(normalizedPng));
            if (preview.isError()) throw new IllegalArgumentException("The selected image could not be prepared for display.");
            selectedLogoBytes = normalizedPng;
            logoPreview.setImage(preview);
            logoPathLabel.setText(file.getName() + " (ready to save)");
        } catch (Exception e) {
            AppLogger.error("Select pharmacy logo", e);
            NotificationDialog.error("Pharmacy settings could not be saved. Please try again.", "Operation failed");
        }
    }

    @FXML private void handleBackupDatabase() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save MEDIPHARM database backup");
        chooser.setInitialFileName("Medipharm-backup-" +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".db");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("SQLite database", "*.db"));
        File destination = chooser.showSaveDialog(pharmacyNameField.getScene().getWindow());
        if (destination == null) return;
        try {
            Path backup = Database.backupTo(destination.toPath());
            statusLabel.setText("Database backup created: " + backup);
            NotificationDialog.success("A consistent SQLite backup was saved successfully.", "Backup completed");
        } catch (Exception error) {
            AppLogger.error("Create SQLite database backup", error);
            statusLabel.setText("Database backup failed. Please choose another location and try again.");
            NotificationDialog.error("The database backup could not be created.", "Backup failed");
        }
    }

    @FXML private void handleRestoreDatabase() {
        Alert confirm = new Alert(Alert.AlertType.WARNING,
                "Restoring replaces the current MEDIPHARM database. A safety backup of the current database will be created automatically. The application will close after restoration; reopen it to use the restored data.",
                ButtonType.CANCEL, ButtonType.OK);
        confirm.setTitle("Restore database");
        confirm.setHeaderText("Replace the current pharmacy database?");
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose MEDIPHARM database backup");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("SQLite database", "*.db", "*.sqlite", "*.sqlite3"));
        File source = chooser.showOpenDialog(pharmacyNameField.getScene().getWindow());
        if (source == null) return;
        try {
            Path safetyBackup = Database.restoreFrom(source.toPath());
            Alert success = new Alert(Alert.AlertType.INFORMATION,
                    "The database was restored successfully. A safety copy of the database that was replaced is stored at:\n"
                            + safetyBackup + "\n\nMEDIPHARM will now close. Reopen the application to continue.",
                    ButtonType.OK);
            success.setTitle("Database restored");
            success.setHeaderText("Restore completed");
            success.showAndWait();
            Platform.exit();
        } catch (Exception error) {
            AppLogger.error("Restore SQLite database backup", error);
            statusLabel.setText("Database restore failed. The current database was not intentionally changed.");
            NotificationDialog.error("The selected backup could not be restored. Please verify the backup file.", "Restore failed");
        }
    }

    @FXML private void handleSave() {
        try {
            PharmacyBrandingService.saveBranding(pharmacyNameField.getText(), mottoField.getText(), selectedLogoBytes);
            selectedLogoBytes = null;
            loadCurrent();
            var stage = (javafx.stage.Stage) pharmacyNameField.getScene().getWindow();
            stage.setTitle(PharmacyBrandingService.getBranding().pharmacyName());
            Image savedLogo = PharmacyBrandingService.loadLogoImage();
            if (savedLogo != null) stage.getIcons().setAll(savedLogo);
            statusLabel.setText("Pharmacy identity saved. New screens and receipts will use these details.");
            NotificationDialog.success("Pharmacy name, motto and logo have been saved.", "Settings saved");
        } catch (Exception e) {
            AppLogger.error("Save pharmacy identity settings", e);
            statusLabel.setText("Pharmacy settings could not be saved. Please try again.");
            NotificationDialog.error("Pharmacy settings could not be saved. Please try again.", "Operation failed");
        }
    }
}
