package medipharm.controllers;
import javafx.collections.FXCollections;import javafx.fxml.FXML;import javafx.scene.control.*;import medipharm.database.MedicineDAO;import medipharm.database.PatientDAO;import medipharm.models.Medicine;import medipharm.models.Patient;import medipharm.models.User;import medipharm.services.DispensingService;
public class DispenseController implements UserAwareController {
 @FXML private ComboBox<Medicine> medicineBox;@FXML private ComboBox<Patient> patientBox;@FXML private TextField quantityField;@FXML private Label statusLabel;private User user;
 @Override public void setUser(User user){this.user=user;}
 @FXML public void initialize(){loadMedicines();if(patientBox!=null)loadPatients();}
 private void loadMedicines(){try{medicineBox.setItems(FXCollections.observableArrayList(MedicineDAO.getAllMedicines()));}catch(Exception e){statusLabel.setText("Database error: "+e.getMessage());}}
 private void loadPatients(){try{patientBox.setItems(FXCollections.observableArrayList(PatientDAO.search("")));}catch(Exception e){statusLabel.setText("Patient lookup failed: "+e.getMessage());}}
 @FXML private void handleDispense(){try{if(user==null)throw new IllegalStateException("No authenticated user.");Medicine m=medicineBox.getValue();if(m==null)throw new IllegalArgumentException("Select a medicine");int q=Integer.parseInt(quantityField.getText().trim());Patient patient=patientBox==null?null:patientBox.getValue();long id=DispensingService.dispense(m.getId(),patient==null?null:patient.getId(),q,user.username,null,null);statusLabel.setText("Dispensing recorded. Transaction #"+id);quantityField.clear();loadMedicines();}catch(Exception e){statusLabel.setText("Dispensing failed: "+e.getMessage());}}
}
