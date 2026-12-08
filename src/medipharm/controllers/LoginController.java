package medipharm.controllers;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import medipharm.database.UserDAO;
import medipharm.models.User;
import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;

public class LoginController {
    @FXML private TextField usernameField;
    @FXML private PasswordField passwordField;
    @FXML private Label statusLabel;
    @FXML private ImageView logoImage;

    @FXML
    private void initialize() {
        // Enter in the username field advances to the password field.
        usernameField.setOnAction(event -> passwordField.requestFocus());
        // Enter in the password field submits the login form exactly like clicking Login.
        passwordField.setOnAction(event -> handleLogin());

        var logoUrl = getClass().getResource("/assets/medipharm-logo.png");
        if (logoUrl != null) {
            logoImage.setImage(new Image(logoUrl.toExternalForm(), true));
        }
    }

    @FXML
    private void handleLogin() {
        try {
            User user = UserDAO.authenticate(usernameField.getText().trim(), passwordField.getText());
            if (user == null) {
                statusLabel.setText("Invalid username or password.");
                NotificationDialog.error("The username or password is incorrect.", "Sign-in failed");
                return;
            }

            FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/Dashboard.fxml"));
            Parent root = loader.load();
            DashboardController controller = loader.getController();

            Stage stage = (Stage) usernameField.getScene().getWindow();
            stage.setScene(new Scene(root, 1100, 700));
            stage.setTitle("Medipharm - Pharmacy Management System");
            controller.setUser(user);
        } catch (Exception exception) {
            AppLogger.error("Login / opening the dashboard", exception);
            statusLabel.setText("Login error: " + exception.getMessage());
            NotificationDialog.error("Login error: " + exception.getMessage(), "Sign-in failed");
        }
    }

    @FXML
    private void handleExit() {
        ((Stage) usernameField.getScene().getWindow()).close();
    }
}
