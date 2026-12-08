package medipharm.controllers;

import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import medipharm.services.AuthService;
import medipharm.models.User;

import java.util.Arrays;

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
        // JavaFX PasswordField exposes text as String; convert immediately, clear
        // the controls, and wipe every mutable password buffer in finally.
        char[] currentPassword = currentPasswordField.getText().toCharArray();
        char[] newPassword = newPasswordField.getText().toCharArray();
        char[] confirmation = confirmPasswordField.getText().toCharArray();
        currentPasswordField.clear();
        newPasswordField.clear();
        confirmPasswordField.clear();

        try {
            if (currentPassword.length == 0 || newPassword.length == 0 || confirmation.length == 0) {
                showError("Complete all password fields.");
                return;
            }
            if (!Arrays.equals(newPassword, confirmation)) {
                showError("The new password and confirmation do not match.");
                return;
            }

            AuthService.changePassword(user.id, currentPassword, newPassword);
            user.mustChangePassword = false;
            messageLabel.setStyle("-fx-text-fill: #167a38; -fx-font-weight: bold;");
            messageLabel.setText("Password changed successfully.");
            NotificationDialog.success("Your password has been changed successfully.", "Password changed");
            if (onPasswordChanged != null) onPasswordChanged.run();
        } catch (IllegalArgumentException exception) {
            showError(exception.getMessage());
        } catch (Exception exception) {
            AppLogger.error("Change password operation", exception);
            showError("Could not change your password. Please try again.");
        } finally {
            Arrays.fill(currentPassword, '\0');
            Arrays.fill(newPassword, '\0');
            Arrays.fill(confirmation, '\0');
            currentPasswordField.clear();
            newPasswordField.clear();
            confirmPasswordField.clear();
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
