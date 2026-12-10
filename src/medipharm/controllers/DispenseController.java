package medipharm.controllers;

import medipharm.util.AppLogger;
import medipharm.util.DominoLoading;
import medipharm.util.NotificationDialog;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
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
    @FXML private TextField quantityField, patientSearchField, newPatientNameField, newPatientPhoneField, newPatientAgeField;
    @FXML private ComboBox<String> newPatientSexBox;
    @FXML private CheckBox registerNewPatientCheckBox;
    @FXML private HBox newPatientFields;
    @FXML private Label statusLabel, historyStatusLabel;
    @FXML private TableView<DispensingHistoryEntry> dispensingTable;
    @FXML private TableColumn<DispensingHistoryEntry,String> transactionColumn, dateColumn,
            patientNumberColumn, patientNameColumn, patientPhoneColumn, patientAgeColumn, patientSexColumn, medicineColumn,
            batchColumn, quantityColumn, totalColumn, dispensedByColumn, prescriptionColumn, diagnosisColumn;
    private User user;
    private long patientSearchSequence;

    @Override public void setUser(User user) { this.user = user; }

    @FXML public void initialize() {
        medicineBox.setVisibleRowCount(12);
        patientBox.setVisibleRowCount(12);
        newPatientSexBox.setItems(FXCollections.observableArrayList("Female", "Male", "Other", "Prefer not to say"));
        newPatientFields.setVisible(false);
        newPatientFields.setManaged(false);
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
        DominoLoading.run(medicineBox, "Loading available medicine batches...",
                InventoryService::dispensableProducts,
                medicines -> medicineBox.setItems(FXCollections.observableArrayList(medicines)),
                error -> {
                    AppLogger.error("Load dispensable medicine products for FEFO dispensing", error);
                    statusLabel.setText("The medicine list is temporarily unavailable.");
                });
    }

    private record PatientChoices(java.util.List<Patient> patients, long matches) { }

    private void loadPatients(String query) {
        final String search = query == null ? "" : query.trim();
        final long request = ++patientSearchSequence;
        DominoLoading.run(patientBox, "Searching patient records...",
                () -> new PatientChoices(PatientService.searchPage(search, 100, 0),
                        PatientService.countMatching(search)),
                result -> {
                    if (request != patientSearchSequence) return;
                    patientBox.setItems(FXCollections.observableArrayList(result.patients()));
                    if (result.matches() > 100) statusLabel.setText("Showing 100 of " + result.matches()
                            + " matching patients. Refine the patient search.");
                    else statusLabel.setText(result.matches() + " matching patient(s).");
                },
                error -> {
                    if (request != patientSearchSequence) return;
                    AppLogger.error("Load patient choices for dispensing", error);
                    statusLabel.setText("Patient search is temporarily unavailable.");
                });
    }

    @FXML private void handleToggleNewPatient() {
        boolean enabled = registerNewPatientCheckBox.isSelected();
        newPatientFields.setVisible(enabled);
        newPatientFields.setManaged(enabled);
        patientBox.setDisable(enabled);
        patientSearchField.setDisable(enabled);
    }

    @FXML private void handlePatientSearch() {
        loadPatients(patientSearchField.getText());
    }

    @FXML private void handleRefreshHistory() {
        loadHistory();
    }

    private void loadHistory() {
        DominoLoading.run(dispensingTable, "Loading dispensing history...",
                () -> DispensingService.recentHistory(HISTORY_LIMIT),
                records -> {
                    dispensingTable.setItems(FXCollections.observableArrayList(records));
                    historyStatusLabel.setText("Showing the latest " + records.size() + " dispensing record(s).");
                },
                error -> {
                    AppLogger.error("Load dispensing history table", error);
                    historyStatusLabel.setText("Dispensing history is temporarily unavailable.");
                });
    }

    @FXML private void handleDispense() {
        try {
            if (user == null) throw new IllegalStateException("No authenticated user.");
            DispensableMedicine medicine = medicineBox.getValue();
            if (medicine == null) throw new IllegalArgumentException("Select an available medicine.");
            Patient patient = patientBox.getValue();
            medipharm.services.ServiceResult<DispensingService.FefoDispenseResult> operation;
            if (registerNewPatientCheckBox.isSelected()) {
                String ageText = newPatientAgeField.getText();
                Integer age = null;
                if (ageText != null && !ageText.isBlank()) {
                    try { age = Integer.valueOf(ageText.trim()); }
                    catch (NumberFormatException invalid) { throw new IllegalArgumentException("Patient age must be a whole number."); }
                }
                Patient newPatient = new Patient(0L, null, newPatientNameField.getText(),
                        newPatientPhoneField.getText(), age, newPatientSexBox.getValue(), null, null);
                int quantity;
                try { quantity = Integer.parseInt(quantityField.getText() == null ? "" : quantityField.getText().trim()); }
                catch (NumberFormatException invalid) { throw new IllegalArgumentException("Quantity must be a whole number greater than zero."); }
                operation = DispensingService.registerAndDispenseFEFOResult(newPatient, medicine.id(),
                        quantity, user.username, null, null);
            } else {
                operation = DispensingService.dispenseFEFOFromFormResult(medicine.id(),
                        patient == null ? null : patient.getId(), quantityField.getText(),
                        user.username, null, null);
            }
            if (!operation.isSuccess()) {
                statusLabel.setText(operation.message());
                if (operation.errorKind() == medipharm.services.ServiceResult.ErrorKind.VALIDATION) {
                    NotificationDialog.warning(operation.message(), "Check dispensing details");
                } else {
                    NotificationDialog.error(operation.message(), "Dispensing failed");
                }
                return;
            }
            DispensingService.FefoDispenseResult result = operation.value();
            String transactionList = result.transactionIds().stream()
                    .map(id -> "#" + id).collect(java.util.stream.Collectors.joining(", "));
            String allocationSummary = String.join("; ", result.allocations());
            String message = "Dispensed successfully using FEFO. Transactions " + transactionList
                    + ". " + allocationSummary + ". Total: " + Money.format(result.totalCents());
            statusLabel.setText(message);
            NotificationDialog.success(message, "Dispensing completed");
            quantityField.clear();
            if (registerNewPatientCheckBox.isSelected()) {
                registerNewPatientCheckBox.setSelected(false);
                handleToggleNewPatient();
                newPatientNameField.clear(); newPatientPhoneField.clear(); newPatientAgeField.clear();
                newPatientSexBox.getSelectionModel().clearSelection();
                loadPatients("");
            }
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
