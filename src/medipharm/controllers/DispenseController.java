package medipharm.controllers;


import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import medipharm.services.InventoryService;
import medipharm.services.PatientService;
import medipharm.models.Medicine;
import medipharm.models.Patient;
import medipharm.models.User;
import medipharm.services.DispensingService;


public class DispenseController implements UserAwareController {
    @FXML private ComboBox<Medicine> medicineBox;
    @FXML private ComboBox<Patient> patientBox;
    @FXML private TextField quantityField,patientSearchField;
    @FXML private Label statusLabel;
    private User user;

    @Override public void setUser(User user){this.user=user;}

    @FXML public void initialize(){
        medicineBox.setVisibleRowCount(12);
        patientBox.setVisibleRowCount(12);
        loadMedicines();
        loadPatients("");
    }

    private void loadMedicines(){
        try{medicineBox.setItems(FXCollections.observableArrayList(InventoryService.dispensableMedicines()));}
        catch(Exception error){
            AppLogger.error("Load dispensable medicine batches",error);
            statusLabel.setText("The medicine list is temporarily unavailable.");
        }
    }

    private void loadPatients(String query){
        try{
            patientBox.setItems(FXCollections.observableArrayList(PatientService.searchPage(query,100,0)));
            long matches=PatientService.countMatching(query);
            if(matches>100)statusLabel.setText("Showing 100 of "+matches+" matching patients. Refine the patient search.");
            else statusLabel.setText(matches+" matching patient(s).");
        }catch(Exception e){AppLogger.error("Load patient choices for dispensing",e);statusLabel.setText("Patient search is temporarily unavailable.");}
    }

    @FXML private void handlePatientSearch(){loadPatients(patientSearchField.getText());}

    @FXML private void handleDispense(){
        try{
            if(user==null)throw new IllegalStateException("No authenticated user.");
            Medicine medicine=medicineBox.getValue();
            if(medicine==null)throw new IllegalArgumentException("Select an available medicine batch.");
            Patient patient=patientBox.getValue();
            long id=DispensingService.dispenseFromForm(medicine.getId(),patient==null?null:patient.getId(),
                    quantityField.getText(),user.username,null,null);
            statusLabel.setText("Dispensing recorded. Transaction #"+id);
            NotificationDialog.success("Dispensing recorded. Transaction #"+id,"Dispensing completed");
            quantityField.clear();
            loadMedicines();
        }catch(IllegalArgumentException error){
            statusLabel.setText(error.getMessage());
            NotificationDialog.warning(error.getMessage(),"Check dispensing details");
        }catch(Exception error){
            AppLogger.error("Dispense medicine",error);
            statusLabel.setText("The dispensing operation failed. Please try again.");
            NotificationDialog.error("The dispensing operation failed. Please try again.","Operation failed");
        }
    }
}