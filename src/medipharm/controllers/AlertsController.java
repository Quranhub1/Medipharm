package medipharm.controllers;


import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import medipharm.util.DominoLoading;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.util.Duration;
import medipharm.models.User;
import medipharm.services.AlertService;
import medipharm.services.AlertService.AlertItem;
import medipharm.services.AlertService.Settings;

public class AlertsController implements UserAwareController {
    @FXML private TableView<AlertItem> alertsTable;
    @FXML private TableColumn<AlertItem,String> severityColumn,typeColumn,medicineColumn,batchColumn,expiryColumn,stockColumn,messageColumn,statusColumn;
    @FXML private TextField warningDaysField,criticalDaysField,criticalStockField,lowStockField,refreshSecondsField;
    @FXML private javafx.scene.layout.BorderPane root;
    @FXML private TitledPane settingsPane;
    @FXML private CheckBox expiredEnabled,expiryEnabled,lowStockEnabled,outOfStockEnabled;
    @FXML private Button saveSettingsButton,acknowledgeButton;
    @FXML private Label totalAlertsLabel,criticalAlertsLabel,warningAlertsLabel,acknowledgedAlertsLabel,statusLabel;

    private User user;
    private Timeline refreshTimeline;

    @Override public void setUser(User user) {
        this.user = user;
        boolean admin = user != null && "ADMIN".equalsIgnoreCase(user.role);
        saveSettingsButton.setDisable(!admin);
        settingsPane.setVisible(admin);
        settingsPane.setManaged(admin);
        if (!admin) statusLabel.setText("Alert preferences can only be changed by an ADMIN. All signed-in roles can review alerts.");
    }

    @FXML public void initialize() {
        severityColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().severity()));
        typeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().type()));
        medicineColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().medicine()));
        batchColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().batch()));
        expiryColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().expiry() == null ? "—" : c.getValue().expiry()));
        stockColumn.setCellValueFactory(c -> new SimpleStringProperty(String.valueOf(c.getValue().stock())));
        messageColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().message()));
        statusColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));
        alertsTable.setPlaceholder(new Label("No active inventory alerts. Your stock is within the configured thresholds."));
        root.sceneProperty().addListener((observable, oldScene, newScene) -> {
            if (newScene == null && refreshTimeline != null) refreshTimeline.stop();
        });
        DominoLoading.run(alertsTable, "Checking inventory alerts...",
                () -> new AlertsSnapshot(AlertService.getSettings(), AlertService.getAlerts()),
                snapshot -> {
                    applySettings(snapshot.settings());
                    applyAlerts(snapshot.alerts());
                    restartAutoRefresh(snapshot.settings().refreshSeconds());
                },
                error -> {
                    AppLogger.error("AlertsController operation", error);
                    statusLabel.setText("An alert operation failed. Please refresh and try again.");
                });
    }

    @FXML private void handleRefresh() {
        statusLabel.setText("Refreshing alerts from the live inventory database...");
        refreshAlerts();
    }

    @FXML private void handleAcknowledge() {
        AlertItem selected = alertsTable.getSelectionModel().getSelectedItem();
        if (selected == null) { statusLabel.setText("Select an alert to acknowledge."); return; }
        if (user == null) { statusLabel.setText("Sign in before acknowledging alerts."); return; }
        try {
            AlertService.acknowledge(selected.key(), user.username);
            refreshAlerts();
            statusLabel.setText("Alert acknowledged. The inventory condition remains monitored until resolved.");
            NotificationDialog.success("The alert has been acknowledged. The inventory condition remains monitored until resolved.", "Alert acknowledged");
        } catch (Exception e) { AppLogger.error("AlertsController operation", e); statusLabel.setText("An alert operation failed. Please refresh and try again."); NotificationDialog.error("An alert operation failed. Please refresh and try again.", "Operation failed"); }
    }

    @FXML private void handleSaveSettings() {
        try {
            Settings settings = AlertService.settingsFromForm(
                warningDaysField.getText(),criticalDaysField.getText(),criticalStockField.getText(),
                lowStockField.getText(),refreshSecondsField.getText(),
                expiredEnabled.isSelected(),expiryEnabled.isSelected(),
                lowStockEnabled.isSelected(),outOfStockEnabled.isSelected()
            );
            AlertService.saveSettings(settings);
            applySettings(settings);
            refreshAlerts();
            restartAutoRefresh(settings.refreshSeconds());
            statusLabel.setText("Alert settings saved successfully.");
            NotificationDialog.success("Alert settings saved successfully.", "Alert settings saved");
        } catch (Exception e) { AppLogger.error("AlertsController operation", e); statusLabel.setText("An alert operation failed. Please refresh and try again."); NotificationDialog.error("An alert operation failed. Please refresh and try again.", "Operation failed"); }
    }


    private record AlertsSnapshot(Settings settings, java.util.List<AlertItem> alerts) { }

    private void applySettings(Settings s) {
        warningDaysField.setText(String.valueOf(s.expiryWarningDays()));
        criticalDaysField.setText(String.valueOf(s.criticalExpiryDays()));
        criticalStockField.setText(String.valueOf(s.criticalStockUnits()));
        lowStockField.setText(String.valueOf(s.lowStockUnits()));
        refreshSecondsField.setText(String.valueOf(s.refreshSeconds()));
        expiredEnabled.setSelected(s.enableExpired());
        expiryEnabled.setSelected(s.enableExpiry());
        lowStockEnabled.setSelected(s.enableLowStock());
        outOfStockEnabled.setSelected(s.enableOutOfStock());
    }

    private void refreshAlerts() {
        DominoLoading.run(alertsTable, "Refreshing inventory alerts...",
                AlertService::getAlerts, this::applyAlerts,
                error -> {
                    AppLogger.error("AlertsController operation", error);
                    statusLabel.setText("An alert operation failed. Please refresh and try again.");
                });
    }

    private void applyAlerts(java.util.List<AlertItem> alerts) {
        alertsTable.setItems(FXCollections.observableArrayList(alerts));
        long critical = alerts.stream().filter(a -> "CRITICAL".equals(a.severity())).count();
        long warning = alerts.stream().filter(a -> "WARNING".equals(a.severity())).count();
        long acknowledged = alerts.stream().filter(AlertItem::isAcknowledged).count();
        totalAlertsLabel.setText(String.valueOf(alerts.size()));
        criticalAlertsLabel.setText(String.valueOf(critical));
        warningAlertsLabel.setText(String.valueOf(warning));
        acknowledgedAlertsLabel.setText(String.valueOf(acknowledged));
    }

    private void restartAutoRefresh(int seconds) {
        if (refreshTimeline != null) refreshTimeline.stop();
        refreshTimeline = new Timeline(new KeyFrame(Duration.seconds(seconds), e -> refreshAlerts()));
        refreshTimeline.setCycleCount(Timeline.INDEFINITE);
        refreshTimeline.play();
    }
}