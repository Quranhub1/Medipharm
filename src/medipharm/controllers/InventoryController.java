package medipharm.controllers;


import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import medipharm.services.InventoryService;
import medipharm.models.Medicine;
import medipharm.models.User;
import medipharm.services.AlertService;
import java.time.LocalDate;

public class InventoryController implements UserAwareController {
    private static final String[] DOSAGE_FORMS = {
        "Tablet","Capsule","Caplet","Chewable tablet","Dispersible tablet",
        "Effervescent tablet","Orodispersible tablet","Sublingual tablet","Buccal tablet",
        "Modified-release tablet","Enteric-coated tablet","Powder","Granules",
        "Oral solution","Syrup","Suspension","Emulsion","Oral drops","Oral gel",
        "Lozenge","Pastille","Mouthwash","Gargle","Mouth spray","Injection","Infusion",
        "Eye drops","Eye ointment","Eye gel","Ear drops","Nasal drops","Nasal spray",
        "Inhaler","Metered-dose inhaler","Dry-powder inhaler","Nebuliser solution",
        "Cream","Ointment","Gel","Lotion","Paste","Topical solution","Topical spray",
        "Foam","Transdermal patch","Suppository","Pessary","Enema","Medicated shampoo",
        "Medicated soap","Oral rehydration salts"
    };

    // Broad therapeutic classes for routine community and hospital pharmacy stock classification.
    private static final String[] MEDICINE_CATEGORIES = {
        "Analgesics (pain relief)","Antipyretics (fever)","NSAIDs & anti-inflammatory medicines",
        "Opioid analgesics","Local anaesthetics","General anaesthetics","Antibiotics",
        "Antimalarials","Antifungals","Antivirals","Antiretrovirals (HIV)",
        "Antituberculosis medicines","Antileprosy medicines","Anthelmintics (deworming)",
        "Antiprotozoals","Antiseptics & disinfectants","Antihistamines","Allergy & anaphylaxis",
        "Cough, cold & flu preparations","Decongestants","Bronchodilators",
        "Asthma & COPD medicines","Corticosteroids","Gastrointestinal medicines",
        "Antacids","Anti-ulcer & acid-reducing medicines","Antiemetics (nausea & vomiting)",
        "Antidiarrhoeals","Laxatives & constipation","Antispasmodics",
        "Oral rehydration & electrolyte preparations","Cardiovascular medicines",
        "Antihypertensives (blood pressure)","Antianginals","Antiarrhythmics",
        "Heart failure medicines","Anticoagulants","Antiplatelets","Thrombolytics",
        "Lipid-lowering medicines","Diuretics","Antidiabetic medicines",
        "Insulins & glucose-lowering medicines","Thyroid medicines",
        "Other endocrine & hormonal medicines","Contraceptives & family planning",
        "Fertility medicines","Obstetric & maternal health medicines",
        "Gynaecological medicines","Urological medicines","Renal medicines",
        "Vitamins","Minerals & nutritional supplements","Iron & haematinics",
        "Blood products & haemostatic agents","Anticancer medicines",
        "Immunosuppressants","Immunomodulators & biologics","Vaccines",
        "Antiallergic & immunological products","Antiepileptics (seizures)",
        "Antidepressants","Antipsychotics","Anxiolytics & sedatives",
        "Medicines for Parkinson's disease","Dementia medicines",
        "Other neurological medicines","Muscle relaxants","Rheumatology medicines",
        "Gout medicines","Bone & osteoporosis medicines","Dermatological medicines",
        "Wound care & dressings","Scabies & lice treatments","Ophthalmic medicines (eye)",
        "Otic medicines (ear)","Nasal & sinus medicines","Dental & oral health medicines",
        "Smoking cessation medicines","Antidotes & poisoning treatment",
        "Emergency & resuscitation medicines","Diagnostic agents & contrast media",
        "Medical gases","Medical devices & consumables","Skin care & emollients",
        "Herbal & traditional medicines","Other / unclassified"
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
        categoryCombo.setVisibleRowCount(16);
        nameColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getName()));
        batchColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getBatch()));
        expiryColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getExpiry()));
        categoryColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getCategory()));
        dosageFormColumn.setCellValueFactory(c->new javafx.beans.property.SimpleStringProperty(c.getValue().getDosageForm()));
        stockColumn.setCellValueFactory(c->new javafx.beans.property.SimpleObjectProperty<>(c.getValue().getStock()));
        medicineTable.setRowFactory(table -> new TableRow<>() {
            @Override protected void updateItem(Medicine medicine, boolean empty) {
                super.updateItem(medicine, empty);
                if (empty || medicine == null) {
                    setStyle("");
                    setTooltip(null);
                } else if (medicine.getStock() <= 0) {
                    setStyle("-fx-background-color: #fee2e2;");
                    setTooltip(new Tooltip("Out of stock"));
                } else if (medicine.getStock() <= medicine.getLowStockLevel()) {
                    setStyle("-fx-background-color: #fff7ed;");
                    setTooltip(new Tooltip("Low stock · threshold " + medicine.getLowStockLevel()));
                } else {
                    setStyle("");
                    setTooltip(null);
                }
            }
        });
        loadMedicines();
    }

    private void loadMedicines() {
        try { medicineTable.setItems(FXCollections.observableArrayList(InventoryService.medicines())); }
        catch(Exception e) { AppLogger.error("InventoryController operation", e); statusLabel.setText("The inventory operation failed. Please check the details and try again."); }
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
            int lowStockThreshold=AlertService.getSettings().lowStockUnits();
            InventoryService.add(m,lowStockThreshold);
            clear();
            loadMedicines();
            statusLabel.setText("Medicine / batch added successfully.");
            NotificationDialog.success("Medicine / batch added successfully.", "Medicine added");
        } catch(Exception e) { AppLogger.error("InventoryController operation", e); statusLabel.setText("The inventory operation failed. Please check the details and try again."); NotificationDialog.error("The inventory operation failed. Please check the details and try again.", "Operation failed"); }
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
