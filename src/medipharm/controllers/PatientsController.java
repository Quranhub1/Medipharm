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
    private static final int PAGE_SIZE = 100;

    @FXML private TableView<Patient> patientsTable;
    @FXML private TableColumn<Patient,String> numberColumn,nameColumn,phoneColumn;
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

    private void load() {
        try {
            activeSearch = searchField.getText() == null ? "" : searchField.getText().trim();
            long matches = PatientService.countMatching(activeSearch);
            pageCount = matches == 0 ? 1 : ((matches - 1) / PAGE_SIZE) + 1;
            currentPage = 0;
            loadPage();
            statusLabel.setText(PatientService.patientCount() + " registered patient(s) · no patient-count limit");
        } catch (Exception e) {
            AppLogger.error("Load patient registry", e);
            statusLabel.setText("The patient registry is temporarily unavailable. Please try again.");
        }
    }

    private void loadPage() {
        try {
            long offset = Math.multiplyExact(currentPage, (long)PAGE_SIZE);
            patientsTable.setItems(FXCollections.observableArrayList(
                    PatientService.searchPage(activeSearch, PAGE_SIZE, offset)));
            patientPageLabel.setText("Page " + (currentPage + 1) + " of " + pageCount);
            previousPageButton.setDisable(currentPage == 0);
            nextPageButton.setDisable(currentPage + 1 >= pageCount);
        } catch (Exception e) {
            AppLogger.error("Load patient registry page", e);
            patientsTable.getItems().clear();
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
            PatientService.registerFromForm(numberField.getText(),nameField.getText(),phoneField.getText(),
                    ageField.getText(),sexBox.getValue(),allergiesArea.getText(),notesArea.getText());
            clear();
            load();
            statusLabel.setText("Patient registered successfully. The registry has no patient-count limit.");
            NotificationDialog.success("Patient registered successfully.","Patient registered");
        }catch(IllegalArgumentException error){
            statusLabel.setText(error.getMessage());
            NotificationDialog.warning(error.getMessage(),"Check patient details");
        }catch(Exception error){
            AppLogger.error("Save patient",error);
            statusLabel.setText("The patient operation failed. Please check the details and try again.");
            NotificationDialog.error("The patient operation failed. Please try again.","Operation failed");
        }finally{
            Platform.runLater(()->{
                saveInProgress=false;
                if(savePatientButton!=null)savePatientButton.setDisable(false);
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


}
