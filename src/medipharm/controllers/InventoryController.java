package medipharm.controllers;
import javafx.collections.FXCollections; import javafx.fxml.FXML; import javafx.scene.control.*; import medipharm.database.MedicineDAO; import medipharm.models.Medicine;
public class InventoryController {
 @FXML private TableView<Medicine> medicineTable; @FXML private TableColumn<Medicine,String> nameColumn,batchColumn,expiryColumn; @FXML private TableColumn<Medicine,Integer> stockColumn; @FXML private TextField nameField,strengthField,priceField,stockField,batchField,expiryField; @FXML private Label statusLabel;
 @FXML public void initialize(){nameColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getName()));batchColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getBatch()));expiryColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getExpiry()));stockColumn.setCellValueFactory(c->new javafx.beans.property.SimpleObjectProperty<>(c.getValue().getStock()));loadMedicines();}
 private void loadMedicines(){try{medicineTable.setItems(FXCollections.observableArrayList(MedicineDAO.getAllMedicines()));}catch(Exception e){statusLabel.setText("Database error: "+e.getMessage());}}
 @FXML private void handleAdd(){try{Medicine m=new Medicine(0,nameField.getText(),strengthField.getText(),Medicine.parseCents(priceField.getText()),Integer.parseInt(stockField.getText()),"",batchField.getText(),expiryField.getText(),null);MedicineDAO.add(m);clear();loadMedicines();statusLabel.setText("Medicine added");}catch(Exception e){statusLabel.setText("Could not add: "+e.getMessage());}}
 private void clear(){nameField.clear();strengthField.clear();priceField.clear();stockField.clear();batchField.clear();expiryField.clear();}
}
