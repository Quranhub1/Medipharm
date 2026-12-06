package medipharm.controllers;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import medipharm.models.User;
import medipharm.services.InventoryService;

public class DashboardController {
    @FXML private StackPane centerPane;
    @FXML private Label welcomeLabel;
    @FXML private Label totalDrugsLabel;

    private User currentUser;

    @FXML
    public void initialize() {
        refreshTotals();
        loadScreen("Overview.fxml");
    }

    public void setUser(User user) {
        currentUser = user;
        if (welcomeLabel != null) {
            welcomeLabel.setText("Welcome, " + user.username);
        }
        if (user.mustChangePassword) {
            loadChangePasswordScreen();
        }
    }

    @FXML private void handleOverview() { loadScreen("Overview.fxml"); }
    @FXML private void handleDispense() { loadScreen("Dispense.fxml"); }
    @FXML private void handleInventory() { loadScreen("Inventory.fxml"); }
    @FXML private void handlePatients() { loadScreen("Patients.fxml"); }
    @FXML private void handleReports() { loadScreen("Reports.fxml"); }
    @FXML private void handleUsers() { loadScreen("Users.fxml"); }
    @FXML private void handleChangePassword() { loadChangePasswordScreen(); }

    @FXML
    private void handleLogout() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/Login.fxml"));
            Parent root = loader.load();
            javafx.stage.Stage stage = (javafx.stage.Stage) centerPane.getScene().getWindow();
            stage.setScene(new javafx.scene.Scene(root, 900, 600));
            stage.setTitle("Medipharm - Pharmacy Management System");
            currentUser = null;
        } catch (Exception exception) {
            new Alert(Alert.AlertType.ERROR, "Could not return to login: " + exception.getMessage()).showAndWait();
        }
    }

    public void refreshTotals() {
        try {
            totalDrugsLabel.setText(String.valueOf(InventoryService.totalUnits()));
        } catch (Exception exception) {
            totalDrugsLabel.setText("0");
        }
    }

    private void loadChangePasswordScreen() {
        if (currentUser == null) {
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/ChangePassword.fxml"));
            Parent root = loader.load();
            ChangePasswordController controller = loader.getController();
            controller.setUser(currentUser, () -> {
                currentUser.mustChangePassword = false;
                loadScreen("Overview.fxml");
            });
            centerPane.getChildren().setAll(root);
        } catch (Exception exception) {
            exception.printStackTrace();
            new Alert(Alert.AlertType.ERROR,
                    "Failed to open Change Password page.\n" + exception.getMessage()).showAndWait();
        }
    }

    private void loadScreen(String file) {
        try {
            Parent root = FXMLLoader.load(getClass().getResource("/views/" + file));
            centerPane.getChildren().setAll(root);
        } catch (Exception exception) {
            exception.printStackTrace();
            new Alert(Alert.AlertType.ERROR,
                    "Failed to load " + file + "\n" + exception.getMessage()).showAndWait();
        }
    }
}
