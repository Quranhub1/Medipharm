package medipharm.controllers;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.Region;
import medipharm.services.PatientService;
import medipharm.models.Patient;
import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;

public class PatientsController {
    private static final int PAGE_SIZE = 100;

    @FXML private TableView<Patient> patientsTable;
    @FXML private TableColumn<Patient,String> numberColumn,nameColumn,phoneColumn;
    @FXML private TextField numberField,nameField,phoneField,ageField,searchField;
    @FXML private ComboBox<String> sexBox;
    @FXML private TextArea allergiesArea,notesArea,historyArea;
    @FXML private Label statusLabel;
    @FXML private Button savePatientButton;
    @FXML private Pagination patientPagination;
    private boolean saveInProgress;
    private String activeSearch = "";

    @FXML public void initialize() {
        numberColumn.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getPatientNumber()));
        nameColumn.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getFullName()));
        phoneColumn.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getPhone()));
        sexBox.getItems().setAll("FEMALE","MALE","OTHER","PREFER NOT TO SAY");
        sexBox.setPromptText("Sex (optional)");
        sexBox.setVisibleRowCount(4);
        patientsTable.getSelectionModel().selectedItemProperty().addListener((o,a,b) -> showHistory(b));
        patientPagination.setPageFactory(index -> {
            loadPage(index);
            return new Region();
        });
        load();
    }

    @FXML private void handleSearch() { load(); }

    private void load() {
        try {
            activeSearch = searchField.getText() == null ? "" : searchField.getText().trim();
            long matches = PatientService.countMatching(activeSearch);
            long pageCount = matches == 0 ? 1 : ((matches - 1) / PAGE_SIZE) + 1;
            // JavaFX Pagination uses an int page index; the underlying registry and
            // SQLite patient IDs remain uncapped and 64-bit.
            patientPagination.setPageCount((int)Math.min(Integer.MAX_VALUE, pageCount));
            patientPagination.setCurrentPageIndex(0);
            loadPage(0);
            statusLabel.setText(PatientService.patientCount() + " registered patient(s) · no patient-count limit");
        } catch (Exception e) {
            AppLogger.error("Load patient registry", e);
            statusLabel.setText("The patient registry is temporarily unavailable. Please try again.");
        }
    }

    private void loadPage(int pageIndex) {
        try {
            long offset = Math.multiplyExact((long)pageIndex, PAGE_SIZE);
            patientsTable.setItems(FXCollections.observableArrayList(
                    PatientService.searchPage(activeSearch, PAGE_SIZE, offset)));
        } catch (Exception e) {
            AppLogger.error("Load patient registry page", e);
            patientsTable.getItems().clear();
            statusLabel.setText("Could not load this patient page. Please try again.");
        }
    }

    @FXML private void handleAdd() {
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
            Patient patient = new Patient(0L, blank(numberField.getText()), fullName,
                    blank(phoneField.getText()), age, sexBox.getValue(),
                    blank(allergiesArea.getText()), blank(notesArea.getText()));
            PatientService.register(patient);
            clear();
            load();
            statusLabel.setText("Patient registered successfully. The registry has no patient-count limit.");
            NotificationDialog.success("Patient registered successfully.", "Patient registered");
        } catch (NumberFormatException e) {
            statusLabel.setText("Age must be a whole number.");
            NotificationDialog.warning("Age must be a whole number.", "Check patient details");
        } catch (IllegalArgumentException e) {
            statusLabel.setText(e.getMessage());
            NotificationDialog.warning(e.getMessage(), "Check patient details");
        } catch (Exception e) {
            AppLogger.error("Save patient", e);
            statusLabel.setText("The patient operation failed. Please check the details and try again.");
            NotificationDialog.error("The patient operation failed. Please try again.", "Operation failed");
        } finally {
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
        numberField.clear();nameField.clear();phoneField.clear();ageField.clear();
        sexBox.getSelectionModel().clearSelection();allergiesArea.clear();notesArea.clear();
    }

    private String blank(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}
