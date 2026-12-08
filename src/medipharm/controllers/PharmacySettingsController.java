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
            statusLabel.setText("Pharmacy settings could not be saved. Please try again.");
        }
    }

    @FXML private void handleChooseLogo() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose pharmacy logo");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Supported logo images", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp", "*.tif", "*.tiff", "*.webp"),
                new FileChooser.ExtensionFilter("PNG images", "*.png"),
                new FileChooser.ExtensionFilter("JPEG images", "*.jpg", "*.jpeg"),
                new FileChooser.ExtensionFilter("GIF images", "*.gif"),
                new FileChooser.ExtensionFilter("BMP images", "*.bmp"),
                new FileChooser.ExtensionFilter("TIFF images", "*.tif", "*.tiff"),
                new FileChooser.ExtensionFilter("WebP images", "*.webp"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        File file = chooser.showOpenDialog(pharmacyNameField.getScene().getWindow());
        if (file == null) return;
        try {
            byte[] sourceBytes = Files.readAllBytes(file.toPath());
            byte[] normalizedPng = PharmacyBrandingService.normalizeLogoImage(sourceBytes);
            Image preview = new Image(new java.io.ByteArrayInputStream(normalizedPng));
            if (preview.isError()) throw new IllegalArgumentException("The selected image could not be prepared for display.");
            selectedLogoBytes = normalizedPng;
            logoPreview.setImage(preview);
            logoPathLabel.setText(file.getName() + " (ready to save)");
        } catch (Exception e) {
            AppLogger.error("Select pharmacy logo", e);
            NotificationDialog.error("Pharmacy settings could not be saved. Please try again.", "Operation failed");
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
            statusLabel.setText("Pharmacy settings could not be saved. Please try again.");
            NotificationDialog.error("Pharmacy settings could not be saved. Please try again.", "Operation failed");
        }
    }
}
