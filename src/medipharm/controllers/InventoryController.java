package medipharm.controllers;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import medipharm.database.MedicineDAO;
import medipharm.models.Medicine;
import medipharm.models.User;

import java.time.LocalDate;
import java.util.Locale;

public class InventoryController implements UserAwareController {
    private static final String[] DOSAGE_FORMS = {
        "Tablet", "Capsule", "Caplet", "Chewable tablet", "Dispersible tablet",
        "Effervescent tablet", "Orodispersible tablet", "Sublingual tablet",
        "Buccal tablet", "Modified-release tablet", "Enteric-coated tablet",
        "Powder", "Granules", "Oral solution", "Syrup", "Suspension",
        "Emulsion", "Oral drops", "Oral gel", "Lozenge", "Pastille",
        "Mouthwash", "Gargle", "Mouth spray", "Injection", "Infusion",
        "Eye drops", "Eye ointment", "Eye gel", "Ear drops", "Nasal drops",
        "Nasal spray", "Inhaler", "Metered-dose inhaler", "Dry-powder inhaler",
        "Nebuliser solution", "Cream", "Ointment", "Gel", "Lotion", "Paste",
        "Topical solution", "Topical spray", "Foam", "Transdermal patch",
        "Suppository", "Pessary", "Enema", "Medicated shampoo", "Medicated soap",
        "Oral rehydration salts"
    };

    private static final String[] MEDICINE_CATEGORIES = {
        "Analgesics & antipyretics", "Antibiotics", "Antimalarials", "Antifungals",
        "Antivirals", "Anthelmintics", "Antihistamines & allergy", "Respiratory",
        "Gastrointestinal", "Cardiovascular", "Antihypertensives", "Antidiabetics",
        "Dermatological", "Ophthalmic", "Ear, nose & throat", "Vitamins & minerals",
        "Reproductive & maternal health", "Hormonal medicines", "Mental health & CNS",
        "Musculoskeletal", "Antiseptics & disinfectants", "First aid",
        "Oral health", "Medical devices & supplies", "Other"
    };

    @FXML private TableView<Medicine> medicineTable;
    @FXML private TableColumn<Medicine,String> nameColumn,batchColumn,expiryColumn,categoryColumn,dosageFormColumn;
    @FXML private TableColumn<Medicine,Integer> stockColumn;
    @FXML private TextField nameField,strengthField,priceField,stockField,batchField,barcodeField,costPriceField;
    @FXML private ComboBox<String> dosageFormCombo,categoryCombo;
    @FXML private DatePicker expiryPicker;
    @FXML private Button addMedicineButton;
    @FXML private Label statusLabel;

    @Override public void setUser(User user) {
        boolean canManage=user!=null&&("ADMIN".equalsIgnoreCase(user.role)||"PHARMACIST".equalsIgnoreCase(user.role));
        addMedicineButton.setDisable(!canManage);
        if(!canManage)statusLabel.setText("Inventory changes require ADMIN or PHARMACIST access.");
    }

    @FXML public void initialize() {
        dosageFormCombo.setItems(FXCollections.observableArrayList(DOSAGE_FORMS));
        categoryCombo.setItems(FXCollections.observableArrayList(MEDICINE_CATEGORIES));
        dosageFormCombo.setVisibleRowCount(14);
        categoryCombo.setVisibleRowCount(12);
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
            String batch=blank(batchField.getText());
            LocalDate expiry=expiryPicker.getValue();
            if(dosageForm==null||dosageForm.isBlank())throw new IllegalArgumentException("Select a dosage form.");
            if(batch==null)throw new IllegalArgumentException("Enter the batch number.");
            if(expiry==null)throw new IllegalArgumentException("Select the expiry date.");
            if(expiry.isBefore(LocalDate.now()))throw new IllegalArgumentException("Expiry date cannot be in the past.");
            double sellingPrice=parsePositiveMoney(priceField.getText(),"Selling price");
            double buyingPrice=parsePositiveMoney(costPriceField.getText(),"Buying price");
            int stock=parsePositiveQuantity(stockField.getText());
            Medicine m=new Medicine(0,blank(nameField.getText()),blank(strengthField.getText()),
                sellingPrice,stock,"",batch,expiry.toString(),null,blank(barcodeField.getText()),
                categoryCombo.getValue(),buyingPrice,dosageForm);
            MedicineDAO.add(m);
            clear();
            loadMedicines();
            statusLabel.setText("Medicine / batch added successfully.");
        } catch(Exception e) { statusLabel.setText("Could not add medicine: "+e.getMessage()); }
    }

    private double parsePositiveMoney(String value,String field) {
        try {
            double amount=Double.parseDouble(value==null?"":value.trim());
            if(!Double.isFinite(amount)||amount<=0)throw new NumberFormatException();
            return amount;
        } catch(NumberFormatException e) {
            throw new IllegalArgumentException(field+" must be a number greater than zero.");
        }
    }

    private int parsePositiveQuantity(String value) {
        try {
            int quantity=Integer.parseInt(value==null?"":value.trim());
            if(quantity<=0)throw new NumberFormatException();
            return quantity;
        } catch(NumberFormatException e) {
            throw new IllegalArgumentException("Stock amount must be a whole number greater than zero.");
        }
    }

    private String blank(String value) { return value==null||value.isBlank()?null:value.trim(); }

    private void clear() {
        nameField.clear();strengthField.clear();priceField.clear();stockField.clear();
        batchField.clear();barcodeField.clear();costPriceField.clear();
        expiryPicker.setValue(null);
        dosageFormCombo.getSelectionModel().clearSelection();
        categoryCombo.getSelectionModel().clearSelection();
    }
}