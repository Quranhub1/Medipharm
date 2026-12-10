package medipharm.controllers;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import medipharm.services.PatientService;
import medipharm.models.Patient;
import medipharm.models.view.PatientView;
import medipharm.util.AppLogger;
import medipharm.util.DominoLoading;
import medipharm.util.NotificationDialog;

public class PatientsController {
    private static final int PAGE_SIZE = 100;

    @FXML private TableView<PatientView> patientsTable;
    @FXML private TableColumn<PatientView,String> numberColumn,nameColumn,phoneColumn;
    @FXML private TextField numberField,nameField,phoneField,ageField,searchField;
    @FXML private ComboBox<String> sexBox;
    @FXML private TextArea allergiesArea,notesArea,historyArea;
    @FXML private Label statusLabel;
    @FXML private Button savePatientButton;
    @FXML private Button previousPageButton,nextPageButton;
    @FXML private Label patientPageLabel;
    private boolean saveInProgress;
    private String activeSearch = "";
    private long currentPage = 0;
    private long pageCount = 1;

    @FXML public void initialize() {
        numberColumn.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getPatientNumber()));
        nameColumn.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getFullName()));
        phoneColumn.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getPhone()));
        sexBox.getItems().setAll("FEMALE","MALE","OTHER","PREFER NOT TO SAY");
        sexBox.setPromptText("Sex (optional)");
        sexBox.setVisibleRowCount(4);
        patientsTable.getSelectionModel().selectedItemProperty().addListener((o,a,b) -> showHistory(b));
        load();
    }

    @FXML private void handleSearch() { load(); }

    private record PatientPageData(long matches, long total, java.util.List<PatientView> patients) { }

    private void load() {
        activeSearch = searchField.getText() == null ? "" : searchField.getText().trim();
        final String query = activeSearch;
        DominoLoading.run(patientsTable, "Loading patient registry...",
                () -> {
                    long matches = PatientService.countMatching(query);
                    long total = PatientService.patientCount();
                    java.util.List<PatientView> rows = PatientService.searchPageViews(query, PAGE_SIZE, 0);
                    return new PatientPageData(matches, total, rows);
                },
                result -> {
                    pageCount = result.matches() == 0 ? 1 : ((result.matches() - 1) / PAGE_SIZE) + 1;
                    currentPage = 0;
                    patientsTable.setItems(FXCollections.observableArrayList(result.patients()));
                    patientPageLabel.setText("Page 1 of " + pageCount);
                    previousPageButton.setDisable(true);
                    nextPageButton.setDisable(pageCount <= 1);
                    statusLabel.setText(result.total() + " registered patient(s) · no patient-count limit");
                },
                error -> {
                    AppLogger.error("Load patient registry", error);
                    statusLabel.setText("The patient registry is temporarily unavailable. Please try again.");
                });
    }

    private void loadPage() {
        final long requestedPage = currentPage;
        final String query = activeSearch;
        try {
            long offset = Math.multiplyExact(requestedPage, (long) PAGE_SIZE);
            DominoLoading.run(patientsTable, "Loading patient records...",
                    () -> PatientService.searchPageViews(query, PAGE_SIZE, offset),
                    rows -> {
                        patientsTable.setItems(FXCollections.observableArrayList(rows));
                        patientPageLabel.setText("Page " + (requestedPage + 1) + " of " + pageCount);
                        previousPageButton.setDisable(requestedPage == 0);
                        nextPageButton.setDisable(requestedPage + 1 >= pageCount);
                    },
                    error -> {
                        AppLogger.error("Load patient registry page", error);
                        statusLabel.setText("Could not load this patient page. Please try again.");
                    });
        } catch (ArithmeticException e) {
            AppLogger.error("Calculate patient page offset", e);
            statusLabel.setText("Could not load this patient page. Please try again.");
        }
    }

    @FXML private void handlePreviousPage() { if (currentPage > 0) { currentPage--; loadPage(); } }
    @FXML private void handleNextPage() { if (currentPage + 1 < pageCount) { currentPage++; loadPage(); } }

    @FXML private void handleAdd() {
        if(saveInProgress)return;
        saveInProgress=true;
        if(savePatientButton!=null)savePatientButton.setDisable(true);
        try{
            var result = PatientService.registerFromFormResult(numberField.getText(),nameField.getText(),phoneField.getText(),
                    ageField.getText(),sexBox.getValue(),allergiesArea.getText(),notesArea.getText());
            if (!result.isSuccess()) {
                statusLabel.setText(result.message());
                if (result.errorKind() == medipharm.services.ServiceResult.ErrorKind.VALIDATION) {
                    NotificationDialog.warning(result.message(), "Check patient details");
                } else {
                    NotificationDialog.error(result.message(), "Patient operation failed");
                }
                return;
            }
            clear();
            load();
            statusLabel.setText("Patient registered successfully. The registry has no patient-count limit.");
            NotificationDialog.success("Patient registered successfully.","Patient registered");
        }finally{
            Platform.runLater(()->{
                saveInProgress=false;
                if(savePatientButton!=null)savePatientButton.setDisable(false);
            });
        }
    }

    private void showHistory(PatientView patient) {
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


}
