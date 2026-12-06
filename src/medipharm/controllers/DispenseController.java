package medipharm.controllers;
import javafx.collections.FXCollections; import javafx.fxml.FXML; import javafx.scene.control.*; import medipharm.database.MedicineDAO; import medipharm.models.Medicine; import medipharm.services.InventoryService;
public class DispenseController { @FXML private ComboBox<Medicine> medicineBox; @FXML private TextField quantityField; @FXML private Label statusLabel;
 @FXML public void initialize(){loadMedicines();}
 private void loadMedicines(){try{medicineBox.setItems(FXCollections.observableArrayList(MedicineDAO.getAllMedicines()));}catch(Exception e){statusLabel.setText("Database error: "+e.getMessage());}}
 @FXML private void handleDispense(){try{Medicine m=medicineBox.getValue();int q=Integer.parseInt(quantityField.getText());if(m==null)throw new IllegalArgumentException("Select a medicine");InventoryService.dispense(m.getId(),q);statusLabel.setText("Dispensed "+q+" unit(s) of "+m.getName());loadMedicines();quantityField.clear();}catch(Exception e){statusLabel.setText("Dispensing failed: "+e.getMessage());}}
}
