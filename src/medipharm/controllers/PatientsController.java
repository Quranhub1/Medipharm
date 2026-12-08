package medipharm.controllers;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import medipharm.services.PatientService;
import medipharm.models.Patient;
import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;

public class PatientsController {
    @FXML private TableView<Patient> patientsTable;
    @FXML private TableColumn<Patient,String> numberColumn,nameColumn,phoneColumn;
    @FXML private TextField numberField,nameField,phoneField,ageField,searchField;
    @FXML private ComboBox<String> sexBox;
    @FXML private TextArea allergiesArea,notesArea,historyArea;
    @FXML private Label statusLabel;
    @FXML private Button savePatientButton;
    private boolean saveInProgress;

    @FXML public void initialize() {
        numberColumn.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getPatientNumber()));
        nameColumn.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getFullName()));
        phoneColumn.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getPhone()));
        sexBox.setItems(FXCollections.observableArrayList("FEMALE","MALE","OTHER","PREFER NOT TO SAY"));
        sexBox.setPromptText("Sex (optional)");
        sexBox.setVisibleRowCount(4);
        patientsTable.getSelectionModel().selectedItemProperty().addListener((o,a,b) -> showHistory(b));
        load();
    }

    @FXML private void handleSearch() { load(); }

    private void load() {
        try {
            patientsTable.setItems(FXCollections.observableArrayList(PatientService.search(searchField.getText())));
            statusLabel.setText(PatientService.patientCount() + " registered patient(s) · no record limit");
        } catch (Exception e) {
            AppLogger.error("Load patient registry", e);
            statusLabel.setText("The patient operation failed. Please check the details and try again.");
        }
    }

    @FXML private void handleAdd() {
        // Ignore a second click/event while the previous save is being processed.
        if (saveInProgress) return;
        String fullName = nameField.getText() == null ? "" : nameField.getText().trim();
        if (fullName.isEmpty()) {
            statusLabel.setText("Enter the patient's full name before saving.");
            nameField.requestFocus();
            return;
        }

        saveInProgress = true;
        if (savePatientButton != null) savePatientButton.setDisable(true);
        try {
            Integer age = ageField.getText() == null || ageField.getText().isBlank()
                    ? null : Integer.valueOf(ageField.getText().trim());
            if (age != null && (age < 0 || age > 130)) {
                throw new IllegalArgumentException("Enter a valid age between 0 and 130.");
            }
            Patient patient = new Patient(0, blank(numberField.getText()), fullName,
                    blank(phoneField.getText()), age, sexBox.getValue(),
                    blank(allergiesArea.getText()), blank(notesArea.getText()));
            PatientService.register(patient);

            // The insert has completed. Refresh failures must never be reported as a
            // failed save because that can lead users to submit the same patient again.
            clear();
            load();
            statusLabel.setText("Patient registered successfully.");
            NotificationDialog.success("Patient registered successfully.", "Patient registered");
        } catch (NumberFormatException e) {
            statusLabel.setText("Age must be a whole number.");
            NotificationDialog.warning("Age must be a whole number.", "Check patient details");
        } catch (IllegalArgumentException e) {
            statusLabel.setText("The patient operation failed. Please check the details and try again.");
            NotificationDialog.warning(e.getMessage(), "Check patient details");
        } catch (Exception e) {
            AppLogger.error("Save patient", e);
            statusLabel.setText("The patient operation failed. Please check the details and try again.");
            NotificationDialog.error("The patient operation failed. Please check the details and try again.", "Operation failed");
        } finally {
            // Keep the button locked until the current JavaFX event has completed,
            // preventing rapid repeated clicks from submitting the now-cleared form.
            Platform.runLater(() -> {
                saveInProgress = false;
                if (savePatientButton != null) savePatientButton.setDisable(false);
            });
        }
    }

    private void showHistory(Patient patient) {
        if (historyArea == null) return;
        if (patient == null) { historyArea.clear(); return; }
        try {
            historyArea.setText(String.join("\n", PatientService.dispensingHistory(patient.getId())));
        } catch (Exception e) {
            AppLogger.error("Load patient dispensing history", e);
            historyArea.setText("Patient history is temporarily unavailable.");
        }
    }

    @FXML private void handleClear() { clear(); }

    private void clear() {
        numberField.clear(); nameField.clear(); phoneField.clear(); ageField.clear();
        sexBox.getSelectionModel().clearSelection(); allergiesArea.clear(); notesArea.clear();
    }

    private String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
