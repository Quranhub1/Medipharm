package medipharm.controllers;


import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import medipharm.config.Database;
import medipharm.database.UserDAO;
import medipharm.models.User;

import java.io.IOException;
import java.nio.file.Files;

public class ChangePasswordController {
    @FXML private PasswordField currentPasswordField;
    @FXML private PasswordField newPasswordField;
    @FXML private PasswordField confirmPasswordField;
    @FXML private Label messageLabel;

    private User user;
    private Runnable onPasswordChanged;

    public void setUser(User user, Runnable onPasswordChanged) {
        this.user = user;
        this.onPasswordChanged = onPasswordChanged;
    }

    @FXML
    private void handleChangePassword() {
        String currentPassword = currentPasswordField.getText();
        String newPassword = newPasswordField.getText();
        String confirmation = confirmPasswordField.getText();

        if (currentPassword == null || currentPassword.isEmpty()
                || newPassword == null || newPassword.isEmpty()
                || confirmation == null || confirmation.isEmpty()) {
            showError("Complete all password fields.");
            return;
        }

        if (!newPassword.equals(confirmation)) {
            showError("The new password and confirmation do not match.");
            confirmPasswordField.clear();
            confirmPasswordField.requestFocus();
            return;
        }

        try {
            UserDAO.changePassword(user.id, currentPassword, newPassword);
            user.mustChangePassword = false;
            currentPasswordField.clear();
            newPasswordField.clear();
            confirmPasswordField.clear();

            try {
                Files.deleteIfExists(Database.getDataDirectory().resolve("INITIAL_ADMIN_CREDENTIALS.txt"));
            } catch (IOException ignored) {
                // Password change has succeeded; an undeleted bootstrap file must not reverse it.
            }

            messageLabel.setStyle("-fx-text-fill: #167a38; -fx-font-weight: bold;");
            messageLabel.setText("Password changed successfully.");
            NotificationDialog.success("Your password has been changed successfully.", "Password changed");
            if (onPasswordChanged != null) {
                onPasswordChanged.run();
            }
        } catch (IllegalArgumentException exception) {
            showError(exception.getMessage());
        } catch (Exception exception) {
            AppLogger.error("Change password operation", exception);
            showError("Could not change password: " + exception.getMessage());
        }
    }

    @FXML
    private void handleClear() {
        currentPasswordField.clear();
        newPasswordField.clear();
        confirmPasswordField.clear();
        messageLabel.setText("");
        currentPasswordField.requestFocus();
    }

    private void showError(String message) {
        messageLabel.setStyle("-fx-text-fill: #b42318; -fx-font-weight: bold;");
        messageLabel.setText(message);
    }
}
