package medipharm.controllers;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import medipharm.database.MedicineDAO;
import medipharm.models.Medicine;
import medipharm.models.User;

public class InventoryController implements UserAwareController {
    private static final String[] DOSAGE_FORMS = {
        "Tablet", "Capsule", "Caplet", "Chewable tablet", "Dispersible tablet",
        "Effervescent tablet", "Orodispersible tablet", "Sublingual tablet",
        "Buccal tablet", "Modified-release tablet", "Powder", "Granules",
        "Oral solution", "Syrup", "Suspension", "Emulsion", "Oral drops",
        "Lozenge", "Pastille", "Mouthwash", "Injection", "Infusion",
        "Eye drops", "Eye ointment", "Ear drops", "Nasal drops", "Nasal spray",
        "Inhaler", "Nebuliser solution", "Cream", "Ointment", "Gel", "Lotion",
        "Paste", "Topical solution", "Topical spray", "Foam",
        "Transdermal patch", "Suppository", "Pessary", "Enema",
        "Medicated shampoo"
    };

    @FXML private TableView<Medicine> medicineTable;
    @FXML private TableColumn<Medicine,String> nameColumn,batchColumn,expiryColumn,categoryColumn,dosageFormColumn;
    @FXML private TableColumn<Medicine,Integer> stockColumn;
    @FXML private TextField nameField,strengthField,priceField,stockField,batchField,expiryField,barcodeField,categoryField,costPriceField;
    @FXML private ComboBox<String> dosageFormCombo;
    @FXML private Button addMedicineButton;
    @FXML private Label statusLabel;

    @Override public void setUser(User user) {
        boolean canManage=user!=null&&("ADMIN".equalsIgnoreCase(user.role)||"PHARMACIST".equalsIgnoreCase(user.role));
        addMedicineButton.setDisable(!canManage);
        if(!canManage)statusLabel.setText("Inventory changes require ADMIN or PHARMACIST access.");
    }

    @FXML public void initialize() {
        dosageFormCombo.setItems(FXCollections.observableArrayList(DOSAGE_FORMS));
        nameColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getName()));
        batchColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getBatch()));
        expiryColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getExpiry()));
        categoryColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getCategory()));
        dosageFormColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getDosageForm()));
        stockColumn.setCellValueFactory(c->new javafx.beans.property.SimpleObjectProperty<>(c.getValue().getStock()));
        loadMedicines();
    }

    private void loadMedicines() {
        try { medicineTable.setItems(FXCollections.observableArrayList(MedicineDAO.getAllMedicines())); }
        catch(Exception e) { statusLabel.setText("Database error: "+e.getMessage()); }
    }

    @FXML private void handleAdd() {
        try {
            String dosageForm=dosageFormCombo.getValue();
            if(dosageForm==null||dosageForm.isBlank()) {
                statusLabel.setText("Select a dosage form before adding the medicine.");
                return;
            }
            Medicine m=new Medicine(0,nameField.getText(),strengthField.getText(),
                Double.parseDouble(priceField.getText()),Integer.parseInt(stockField.getText()),
                "",batchField.getText(),expiryField.getText(),null,blank(barcodeField.getText()),
                blank(categoryField.getText()),costPriceField.getText().isBlank()?0:Double.parseDouble(costPriceField.getText()),
                dosageForm);
            MedicineDAO.add(m);
            clear();
            loadMedicines();
            statusLabel.setText("Medicine / batch added.");
        } catch(Exception e) { statusLabel.setText("Could not add: "+e.getMessage()); }
    }

    private String blank(String s) { return s==null||s.isBlank()?null:s.trim(); }
    private void clear() {
        nameField.clear();strengthField.clear();priceField.clear();stockField.clear();
        batchField.clear();expiryField.clear();barcodeField.clear();categoryField.clear();
        costPriceField.clear();dosageFormCombo.getSelectionModel().clearSelection();
    }
}
