package medipharm.controllers;

import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.stage.FileChooser;
import medipharm.config.Database;
import medipharm.models.User;
import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;

import java.io.File;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/** Administrative UI for consistent database backup and validated restore. */
public class BackupController implements UserAwareController {
    @FXML private Button backupButton, restoreButton;
    @FXML private Label statusLabel;
    private User user;

    @Override public void setUser(User user) {
        this.user = user;
        boolean allowed = user != null && "ADMIN".equalsIgnoreCase(user.role);
        backupButton.setDisable(!allowed);
        restoreButton.setDisable(!allowed);
        if (!allowed) statusLabel.setText("Database backup and restore require ADMIN access.");
    }

    @FXML private void handleBackup() {
        if (!requireAdmin()) return;
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save MEDIPHARM database backup");
        chooser.setInitialFileName("Medipharm-backup-" +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".db");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("SQLite database", "*.db"));
        File destination = chooser.showSaveDialog(backupButton.getScene().getWindow());
        if (destination == null) return;
        try {
            Path created = Database.backupTo(destination.toPath());
            statusLabel.setText("Backup created: " + created);
            NotificationDialog.success("Database backup created successfully at:\n" + created,
                    "Backup completed");
        } catch (Exception error) {
            AppLogger.error("Create MEDIPHARM database backup", error);
            statusLabel.setText("Backup failed. Check the destination and available disk space.");
            NotificationDialog.error("Could not create the database backup.\n" + safeMessage(error),
                    "Backup failed");
        }
    }

    @FXML private void handleRestore() {
        if (!requireAdmin()) return;
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Select MEDIPHARM database backup");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("SQLite database", "*.db"));
        File source = chooser.showOpenDialog(restoreButton.getScene().getWindow());
        if (source == null) return;

        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION);
        confirmation.setTitle("Confirm database restore");
        confirmation.setHeaderText("Replace the current MEDIPHARM database?");
        confirmation.setContentText("The selected backup will be integrity-checked first. A safety backup of the current database will be created automatically. After restore, close and restart MEDIPHARM before continuing.");
        Optional<ButtonType> choice = confirmation.showAndWait();
        if (choice.isEmpty() || choice.get() != ButtonType.OK) return;

        try {
            Path rollback = Database.restoreFrom(source.toPath());
            statusLabel.setText("Restore completed. Safety backup: " + rollback);
            NotificationDialog.success("Database restored. A safety copy of the previous database is at:\n"
                    + rollback + "\n\nClose and restart MEDIPHARM now.",
                    "Restore completed — restart required");
        } catch (Exception error) {
            AppLogger.error("Restore MEDIPHARM database backup", error);
            statusLabel.setText("Restore failed. The current database was not replaced.");
            NotificationDialog.error("Could not restore the selected backup.\n" + safeMessage(error),
                    "Restore failed");
        }
    }

    private boolean requireAdmin() {
        if (user != null && "ADMIN".equalsIgnoreCase(user.role)) return true;
        NotificationDialog.warning("Database backup and restore require ADMIN access.", "Access restricted");
        return false;
    }

    private String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? "Unexpected database operation error." : message;
    }
}
