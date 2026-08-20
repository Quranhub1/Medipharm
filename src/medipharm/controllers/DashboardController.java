package medipharm.controllers;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.AnchorPane;
import medipharm.database.MedicineDAO;

import java.io.IOException;

public class DashboardController {

    @FXML
    private AnchorPane centerPane;

    @FXML
    private Label welcomeLabel;

    @FXML
    private Label totalDrugsLabel;

    @FXML
    private Button OverviewButton, dispenseButton, inventoryButton, reportsButton, userManagerButton, logOutButton;

    private String username;

    @FXML
    public void initialize() {
        updateTotalDrugs();
    }

    public void setUsername(String username) {
        this.username = username;
        welcomeLabel.setText("Welcome, " + username);
    }

    @FXML
    private void handleOverview() {
        loadScreen("Overview.fxml");
    }

    @FXML
    private void handleDispense() {
        loadScreen("Dispense.fxml");
    }

    @FXML
    private void handleInventory() {
        loadScreen("Inventory.fxml");
        updateTotalDrugs();
    }

    @FXML
    private void handleReports() {
        loadScreen("Reports.fxml");
    }

    @FXML
    private void handleUsers() {
        loadScreen("Users.fxml");
    }

    @FXML
    private void handleLogout() {
        System.exit(0);
    }

    private void loadScreen(String fxmlFile) {
        try {
            AnchorPane pane = FXMLLoader.load(getClass().getResource("/views/" + fxmlFile));
            centerPane.getChildren().clear();
            centerPane.getChildren().add(pane);
            AnchorPane.setTopAnchor(pane, 0.0);
            AnchorPane.setBottomAnchor(pane, 0.0);
            AnchorPane.setLeftAnchor(pane, 0.0);
            AnchorPane.setRightAnchor(pane, 0.0);
        } catch (IOException e) {
            e.printStackTrace();
            showAlert("Failed to load " + fxmlFile);
        }
    }

    private void updateTotalDrugs() {
        try {
            int total = MedicineDAO.getAllMedicines().stream()
                    .mapToInt(med -> med.getStock())
                    .sum();
            totalDrugsLabel.setText(String.valueOf(total));
        } catch (Exception e) {
            totalDrugsLabel.setText("0");
            e.printStackTrace();
        }
    }

    private void showAlert(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
