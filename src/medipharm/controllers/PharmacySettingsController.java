package medipharm.controllers;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.stage.FileChooser;
import medipharm.services.PharmacyBrandingService;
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
            statusLabel.setText("Could not load pharmacy identity: " + e.getMessage());
        }
    }

    @FXML private void handleChooseLogo() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose pharmacy logo");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Image files", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp"));
        File file = chooser.showOpenDialog(pharmacyNameField.getScene().getWindow());
        if (file == null) return;
        try {
            byte[] bytes = Files.readAllBytes(file.toPath());
            if (bytes.length == 0 || bytes.length > 5 * 1024 * 1024)
                throw new IllegalArgumentException("Logo must be a valid image smaller than 5 MB.");
            Image preview = new Image(new java.io.ByteArrayInputStream(bytes));
            if (preview.isError()) throw new IllegalArgumentException("The selected file is not a supported image.");
            selectedLogoBytes = bytes;
            logoPreview.setImage(preview);
            logoPathLabel.setText(file.getName() + " (ready to save)");
        } catch (Exception e) {
            AppLogger.error("Select pharmacy logo", e);
            NotificationDialog.error("Could not load the selected logo: " + e.getMessage(), "Logo selection failed");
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
            statusLabel.setText("Could not save pharmacy identity: " + e.getMessage());
            NotificationDialog.error("Could not save pharmacy identity: " + e.getMessage(), "Settings not saved");
        }
    }
}
