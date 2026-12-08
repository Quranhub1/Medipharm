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
import javafx.animation.RotateTransition;
import javafx.util.Duration;
import javafx.scene.transform.Rotate;
import medipharm.services.PharmacyBrandingService;
import medipharm.database.UserDAO;
import medipharm.models.User;
import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;

public class LoginController {
    @FXML private TextField usernameField;
    @FXML private PasswordField passwordField;
    @FXML private Label statusLabel;
    @FXML private ImageView logoImage;
    @FXML private Label pharmacyNameLabel, mottoLabel;

    @FXML
    private void initialize() {
        // Enter in the username field advances to the password field.
        usernameField.setOnAction(event -> passwordField.requestFocus());
        // Enter in the password field submits the login form exactly like clicking Login.
        passwordField.setOnAction(event -> handleLogin());

        try {
            var branding = PharmacyBrandingService.getBranding();
            pharmacyNameLabel.setText(branding.pharmacyName());
            mottoLabel.setText(branding.motto());
            Image configuredLogo = PharmacyBrandingService.loadLogoImage();
            if (configuredLogo != null) logoImage.setImage(configuredLogo);
            else {
                var logoUrl = getClass().getResource("/assets/medipharm-logo.png");
                if (logoUrl != null) logoImage.setImage(new Image(logoUrl.toExternalForm(), true));
            }
            RotateTransition nameSpin = new RotateTransition(Duration.seconds(8), pharmacyNameLabel);
            nameSpin.setAxis(Rotate.Y_AXIS);
            nameSpin.setByAngle(360);
            nameSpin.setCycleCount(RotateTransition.INDEFINITE);
            nameSpin.setAutoReverse(true);
            nameSpin.play();
            RotateTransition mottoSpin = new RotateTransition(Duration.seconds(11), mottoLabel);
            mottoSpin.setAxis(Rotate.X_AXIS);
            mottoSpin.setByAngle(360);
            mottoSpin.setCycleCount(RotateTransition.INDEFINITE);
            mottoSpin.setAutoReverse(true);
            mottoSpin.play();
        } catch (Exception e) {
            AppLogger.error("Load pharmacy branding on login screen", e);
            pharmacyNameLabel.setText("MEDIPHARM");
            mottoLabel.setText("PHARMACY MANAGEMENT SYSTEM");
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
            stage.setTitle(PharmacyBrandingService.getBranding().pharmacyName());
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
