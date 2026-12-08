package medipharm.controllers;


import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import medipharm.services.InventoryService;
import medipharm.models.Medicine;
import medipharm.models.User;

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
    @FXML private TextField nameField,strengthField,priceField,stockField,batchField,barcodeField,costPriceField,searchField;
    @FXML private Button previousPageButton,nextPageButton;
    @FXML private Label pageLabel;
    private static final int PAGE_SIZE=100;
    private long currentPage=0,pageCount=1;
    private String activeSearch="";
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

    @FXML private void handleSearch(){loadMedicines();}

    private void loadMedicines() {
        try{
            activeSearch=searchField.getText()==null?"":searchField.getText().trim();
            long matches=InventoryService.countMatching(activeSearch);
            pageCount=matches==0?1:((matches-1)/PAGE_SIZE)+1;
            currentPage=0;
            loadPage();
            statusLabel.setText(InventoryService.countMatching("")+" active medicine/batch record(s) · no registry cap");
        }catch(Exception error){
            AppLogger.error("Load inventory registry",error);
            statusLabel.setText("The inventory list is temporarily unavailable.");
        }
    }

    private void loadPage(){
        try{
            long offset=Math.multiplyExact(currentPage,(long)PAGE_SIZE);
            medicineTable.setItems(FXCollections.observableArrayList(
                    InventoryService.searchPage(activeSearch,PAGE_SIZE,offset)));
            pageLabel.setText("Page "+(currentPage+1)+" of "+pageCount);
            previousPageButton.setDisable(currentPage==0);
            nextPageButton.setDisable(currentPage+1>=pageCount);
        }catch(Exception error){
            AppLogger.error("Load inventory page",error);
            medicineTable.getItems().clear();
            statusLabel.setText("Could not load this inventory page.");
        }
    }

    @FXML private void handlePreviousPage(){if(currentPage>0){currentPage--;loadPage();}}
    @FXML private void handleNextPage(){if(currentPage+1<pageCount){currentPage++;loadPage();}}

    @FXML private void handleAdd() {
        try {
            InventoryService.addFromForm(nameField.getText(),strengthField.getText(),priceField.getText(),
                    stockField.getText(),batchField.getText(),expiryPicker.getValue(),barcodeField.getText(),
                    categoryCombo.getValue(),costPriceField.getText(),dosageFormCombo.getValue());
            clear();
            loadMedicines();
            statusLabel.setText("Medicine / batch added successfully.");
            NotificationDialog.success("Medicine / batch added successfully.", "Medicine added");
        } catch (IllegalArgumentException e) {
            statusLabel.setText(e.getMessage());
            NotificationDialog.warning(e.getMessage(),"Check medicine details");
        } catch (Exception e) {
            AppLogger.error("Save medicine / batch",e);
            statusLabel.setText("The inventory operation failed. Please check the details and try again.");
            NotificationDialog.error("The inventory operation failed. Please try again.","Operation failed");
        }
    }

    private void clear() {
        nameField.clear();strengthField.clear();priceField.clear();stockField.clear();
        batchField.clear();barcodeField.clear();costPriceField.clear();
        expiryPicker.setValue(null);
        dosageFormCombo.getSelectionModel().clearSelection();
        categoryCombo.getSelectionModel().clearSelection();
    }
}
