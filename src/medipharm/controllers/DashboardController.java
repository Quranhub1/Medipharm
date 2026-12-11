package medipharm.controllers;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import medipharm.util.NotificationDialog;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import medipharm.models.User;
import medipharm.services.PharmacyBrandingService;
import medipharm.util.AppLogger;
import medipharm.util.AppVersion;
import medipharm.security.IdleSessionManager;

public class DashboardController {
    @FXML private StackPane centerPane;
    @FXML private Label pharmacyNameLabel, pharmacyMottoLabel, pharmacyFooterNameLabel, appVersionLabel;
    @FXML private ImageView brandIcon;
    private User currentUser;
    private final IdleSessionManager idleSessionManager = new IdleSessionManager();

    @FXML public void initialize() {
        appVersionLabel.setText("Version " + AppVersion.getVersion());
        try {
            var iconUrl = getClass().getResource("/assets/medipharm-icon.png");
            if (iconUrl != null) brandIcon.setImage(new Image(iconUrl.toExternalForm(), true));
            else {
                Image configuredLogo = PharmacyBrandingService.loadLogoImage();
                if (configuredLogo != null) brandIcon.setImage(configuredLogo);
            }
            var branding = PharmacyBrandingService.getBranding();
            pharmacyNameLabel.setText(branding.pharmacyName());
            pharmacyMottoLabel.setText(branding.motto());
            pharmacyFooterNameLabel.setText(branding.pharmacyName());
        } catch (Exception e) {
            AppLogger.error("Load pharmacy branding on dashboard", e);
            pharmacyNameLabel.setText("MEDIPHARM");
            pharmacyMottoLabel.setText("PHARMACY MANAGEMENT SYSTEM");
            pharmacyFooterNameLabel.setText("MEDIPHARM");
        }
        loadScreen("Overview.fxml");
    }
    public void setUser(User user) {
        currentUser = user;
        idleSessionManager.start(centerPane.getScene(), this::lockIdleSession);
        NotificationDialog.success("Welcome, " + user.username + " (" + user.role + ").", "Login successful");
        if (user.mustChangePassword) loadChangePasswordScreen();
        else loadScreen("Overview.fxml");
    }

    private void lockIdleSession() {
        if (currentUser == null) return;
        currentUser = null;
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/Login.fxml"));
            Parent root = loader.load();
            javafx.stage.Stage stage = (javafx.stage.Stage) centerPane.getScene().getWindow();
            for (javafx.stage.Window window : java.util.List.copyOf(javafx.stage.Window.getWindows())) {
                if (window != stage) window.hide();
            }
            stage.setScene(new javafx.scene.Scene(root, 1180, 760));
            stage.setMaximized(true);
            stage.setTitle(PharmacyBrandingService.getBranding().pharmacyName());
            NotificationDialog.warning("Your session was locked after 1 hour of inactivity. Sign in again to continue.", "Session locked");
        } catch (Exception e) {
            AppLogger.error("Lock inactive MEDIPHARM session", e);
            NotificationDialog.error("The inactive session could not return to the sign-in screen. Close and reopen MEDIPHARM.", "Session lock failed");
        }
    }
    @FXML private void handleOverview() { loadScreen("Overview.fxml"); }
    @FXML private void handlePOS() { loadScreen("POS.fxml"); }
    @FXML private void handleInventory() { loadScreen("Inventory.fxml"); }
    @FXML private void handleAlerts() { loadScreen("Alerts.fxml"); }
    @FXML private void handleDispense() { if (!hasRole("ADMIN", "PHARMACIST")) { deny(); return; } loadScreen("Dispense.fxml"); }
    @FXML private void handlePurchases() { if (!hasRole("ADMIN", "PHARMACIST")) { deny(); return; } loadScreen("Purchases.fxml"); }
    @FXML private void handlePatients() { loadScreen("Patients.fxml"); }
    @FXML private void handleReports() { loadScreen("Reports.fxml"); }
    @FXML private void handleExpenses() { if (!hasRole("ADMIN")) { deny(); return; } loadScreen("Expenses.fxml"); }
    @FXML private void handleAuditLog() { if (!hasRole("ADMIN")) { deny(); return; } loadScreen("AuditLog.fxml"); }
    @FXML private void handleUsers() { if (!hasRole("ADMIN")) { deny(); return; } loadScreen("Users.fxml"); }
    @FXML private void handleChangePassword() { loadChangePasswordScreen(); }
    @FXML private void handleBackupRestore() { if (!hasRole("ADMIN")) { deny(); return; } loadScreen("Backup.fxml"); }
    @FXML private void handlePharmacySettings() { if (!hasRole("ADMIN")) { deny(); return; } loadScreen("PharmacySettings.fxml"); }
    private boolean hasRole(String... roles) {
        if (currentUser == null || !currentUser.active) return false;
        for (String role : roles) if (role.equalsIgnoreCase(currentUser.role)) return true;
        return false;
    }
    private void deny() { NotificationDialog.warning("Your account does not have permission to open this module.", "Access restricted"); }
    @FXML private void handleLogout() {
        idleSessionManager.close();
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/Login.fxml"));
            Parent root = loader.load();
            javafx.stage.Stage stage = (javafx.stage.Stage) centerPane.getScene().getWindow();
            stage.setScene(new javafx.scene.Scene(root, 1180, 760));
            stage.setMaximized(true);
            stage.setTitle(PharmacyBrandingService.getBranding().pharmacyName());
            currentUser = null;
        } catch (Exception e) {
            AppLogger.error("Logout / return to login screen", e);
            NotificationDialog.error("The requested screen could not be opened. Please try again.", "Operation failed");
        }
    }
    private void refreshBranding() {
        try {
            var branding = PharmacyBrandingService.getBranding();
            pharmacyNameLabel.setText(branding.pharmacyName());
            pharmacyMottoLabel.setText(branding.motto());
            pharmacyFooterNameLabel.setText(branding.pharmacyName());
            Image logo = PharmacyBrandingService.loadLogoImage();
            if (logo != null && brandIcon.getImage() == null) brandIcon.setImage(logo);
        } catch (Exception e) { AppLogger.error("Refresh pharmacy branding", e); }
    }
    private void loadChangePasswordScreen() {
        if (currentUser == null) return;
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/ChangePassword.fxml"));
            Parent root = loader.load();
            ChangePasswordController controller = loader.getController();
            controller.setUser(currentUser, () -> { currentUser.mustChangePassword = false; loadScreen("Overview.fxml"); });
            centerPane.getChildren().setAll(root);
        } catch (Exception e) {
            AppLogger.error("Dashboard navigation or page operation", e);
            NotificationDialog.error("The requested screen could not be opened. Please try again.", "Operation failed");
        }
    }
    private void loadScreen(String file) {
        refreshBranding();
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/" + file));
            Parent root = loader.load();
            Object controller = loader.getController();
            if (controller instanceof UserAwareController aware) aware.setUser(currentUser);
            centerPane.getChildren().setAll(root);
        } catch (Exception e) {
            AppLogger.error("Dashboard page loading", e);
            NotificationDialog.error("The requested screen could not be opened. Please try again.", "Operation failed");
        }
    }
}
