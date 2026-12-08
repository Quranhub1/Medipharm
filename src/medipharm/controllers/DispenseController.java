package medipharm.controllers;

import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.beans.property.SimpleStringProperty;
import medipharm.services.InventoryService;
import medipharm.services.PatientService;
import medipharm.models.DispensingHistoryEntry;
import medipharm.models.DispensableMedicine;
import medipharm.util.Money;
import medipharm.models.Patient;
import medipharm.models.User;
import medipharm.services.DispensingService;

public class DispenseController implements UserAwareController {
    private static final int HISTORY_LIMIT = 250;

    @FXML private ComboBox<DispensableMedicine> medicineBox;
    @FXML private ComboBox<Patient> patientBox;
    @FXML private TextField quantityField, patientSearchField;
    @FXML private Label statusLabel, historyStatusLabel;
    @FXML private TableView<DispensingHistoryEntry> dispensingTable;
    @FXML private TableColumn<DispensingHistoryEntry,String> transactionColumn, dateColumn,
            patientNumberColumn, patientNameColumn, patientPhoneColumn, patientAgeColumn, patientSexColumn, medicineColumn,
            batchColumn, quantityColumn, totalColumn, dispensedByColumn, prescriptionColumn, diagnosisColumn;
    private User user;

    @Override public void setUser(User user) { this.user = user; }

    @FXML public void initialize() {
        medicineBox.setVisibleRowCount(12);
        patientBox.setVisibleRowCount(12);
        configureHistoryTable();
        loadMedicines();
        loadPatients("");
        loadHistory();
    }

    private void configureHistoryTable() {
        transactionColumn.setCellValueFactory(c -> cell(c.getValue().getTransactionId()));
        dateColumn.setCellValueFactory(c -> cell(c.getValue().getDispensedAt()));
        patientNumberColumn.setCellValueFactory(c -> cell(c.getValue().getPatientNumber()));
        patientNameColumn.setCellValueFactory(c -> cell(c.getValue().getPatientName()));
        patientPhoneColumn.setCellValueFactory(c -> cell(c.getValue().getPatientPhone()));
        patientAgeColumn.setCellValueFactory(c -> cell(c.getValue().getPatientAge()));
        patientSexColumn.setCellValueFactory(c -> cell(c.getValue().getPatientSex()));
        medicineColumn.setCellValueFactory(c -> cell(c.getValue().getMedicine()));
        batchColumn.setCellValueFactory(c -> cell(c.getValue().getBatch()));
        quantityColumn.setCellValueFactory(c -> cell(c.getValue().getQuantity()));
        totalColumn.setCellValueFactory(c -> cell(c.getValue().getTotal()));
        dispensedByColumn.setCellValueFactory(c -> cell(c.getValue().getDispensedBy()));
        prescriptionColumn.setCellValueFactory(c -> cell(c.getValue().getPrescriptionRef()));
        diagnosisColumn.setCellValueFactory(c -> cell(c.getValue().getDiagnosis()));
        dispensingTable.setPlaceholder(new Label("No dispensing records have been recorded yet."));
    }

    private SimpleStringProperty cell(String value) {
        return new SimpleStringProperty(value == null || value.isBlank() ? "—" : value);
    }

    private void loadMedicines() {
        try {
            medicineBox.setItems(FXCollections.observableArrayList(InventoryService.dispensableProducts()));
        } catch (Exception error) {
            AppLogger.error("Load dispensable medicine products for FEFO dispensing", error);
            statusLabel.setText("The medicine list is temporarily unavailable.");
        }
    }

    private void loadPatients(String query) {
        try {
            patientBox.setItems(FXCollections.observableArrayList(PatientService.searchPage(query, 100, 0)));
            long matches = PatientService.countMatching(query);
            if (matches > 100) statusLabel.setText("Showing 100 of " + matches + " matching patients. Refine the patient search.");
            else statusLabel.setText(matches + " matching patient(s).");
        } catch (Exception e) {
            AppLogger.error("Load patient choices for dispensing", e);
            statusLabel.setText("Patient search is temporarily unavailable.");
        }
    }

    @FXML private void handlePatientSearch() {
        loadPatients(patientSearchField.getText());
    }

    @FXML private void handleRefreshHistory() {
        loadHistory();
    }

    private void loadHistory() {
        try {
            dispensingTable.setItems(FXCollections.observableArrayList(
                    DispensingService.recentHistory(HISTORY_LIMIT)));
            historyStatusLabel.setText("Showing the latest " + dispensingTable.getItems().size()
                    + " dispensing record(s).");
        } catch (Exception error) {
            AppLogger.error("Load dispensing history table", error);
            historyStatusLabel.setText("Dispensing history is temporarily unavailable.");
        }
    }

    @FXML private void handleDispense() {
        try {
            if (user == null) throw new IllegalStateException("No authenticated user.");
            DispensableMedicine medicine = medicineBox.getValue();
            if (medicine == null) throw new IllegalArgumentException("Select an available medicine.");
            Patient patient = patientBox.getValue();
            DispensingService.FefoDispenseResult result = DispensingService.dispenseFEFOFromForm(
                    medicine.id(), patient == null ? null : patient.getId(),
                    quantityField.getText(), user.username, null, null);
            String transactionList = result.transactionIds().stream()
                    .map(id -> "#" + id).collect(java.util.stream.Collectors.joining(", "));
            String allocationSummary = String.join("; ", result.allocations());
            String message = "Dispensed successfully using FEFO. Transactions " + transactionList
                    + ". " + allocationSummary + ". Total: " + Money.format(result.totalCents());
            statusLabel.setText(message);
            NotificationDialog.success(message, "Dispensing completed");
            quantityField.clear();
            loadMedicines();
            loadHistory();
        } catch (IllegalArgumentException error) {
            statusLabel.setText(error.getMessage());
            NotificationDialog.warning(error.getMessage(), "Check dispensing details");
        } catch (Exception error) {
            AppLogger.error("Dispense medicine", error);
            statusLabel.setText("The dispensing operation failed. Please try again.");
            NotificationDialog.error("The dispensing operation failed. Please try again.", "Operation failed");
        }
    }
}
