package medipharm.controllers;


import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.SimpleObjectProperty;
import medipharm.services.InventoryService;
import medipharm.models.*;
import medipharm.services.PurchasingService;
import java.util.*;

public class PurchasesController implements UserAwareController {
    @FXML private ComboBox<Supplier> supplierBox;@FXML private ComboBox<Medicine> medicineBox;
    @FXML private TextField supplierNameField,supplierPhoneField,invoiceField,quantityField,costField;
    @FXML private Button addSupplierButton,receiveButton;
    @FXML private TableView<PurchaseRecord> purchasesTable;
    @FXML private TableColumn<PurchaseRecord,String> dateColumn,invoiceColumn,supplierColumn,medicineColumn;
    @FXML private TableColumn<PurchaseRecord,Number> quantityColumn,costColumn,totalColumn;
    @FXML private Label statusLabel;private User user;
    @Override public void setUser(User user){this.user=user;boolean allowed=user!=null&&("ADMIN".equalsIgnoreCase(user.role)||"PHARMACIST".equalsIgnoreCase(user.role));addSupplierButton.setDisable(!allowed);receiveButton.setDisable(!allowed);if(!allowed)statusLabel.setText("Purchasing requires ADMIN or PHARMACIST access.");}
    @FXML public void initialize(){
        dateColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().getDate()));invoiceColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().getInvoice()));supplierColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().getSupplier()));medicineColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().getMedicine()));quantityColumn.setCellValueFactory(c->new SimpleObjectProperty<Number>(c.getValue().getQuantity()));costColumn.setCellValueFactory(c->new SimpleObjectProperty<Number>(c.getValue().getUnitCost()));totalColumn.setCellValueFactory(c->new SimpleObjectProperty<Number>(c.getValue().getTotal()));
        supplierBox.setVisibleRowCount(12);medicineBox.setVisibleRowCount(12);
        quantityField.setText("1");load();
    }
    private void load(){try{supplierBox.setItems(FXCollections.observableArrayList(PurchasingService.suppliers()));medicineBox.setItems(FXCollections.observableArrayList(InventoryService.medicines()));purchasesTable.setItems(FXCollections.observableArrayList(PurchasingService.recentPurchases(200)));}catch(Exception e){ AppLogger.error("PurchasesController operation", e);statusLabel.setText("The purchasing operation failed. Please check the details and try again.");}}
    @FXML private void handleAddSupplier(){try{if(user==null)throw new SecurityException("Sign in first.");PurchasingService.addSupplier(supplierNameField.getText(),null,supplierPhoneField.getText(),null,null);supplierNameField.clear();supplierPhoneField.clear();load();statusLabel.setText("Supplier added.");NotificationDialog.success("Supplier added successfully.", "Supplier added");}catch(Exception e){ AppLogger.error("PurchasesController operation", e);statusLabel.setText("The purchasing operation failed. Please check the details and try again.");NotificationDialog.error("The purchasing operation failed. Please check the details and try again.", "Operation failed");}}
    @FXML private void handleReceive(){
        try{
            if(user==null)throw new IllegalStateException("No authenticated user.");
            Supplier supplier=supplierBox.getValue();
            Medicine medicine=medicineBox.getValue();
            if(supplier==null||medicine==null)throw new IllegalArgumentException("Select a supplier and medicine.");
            long id=PurchasingService.receiveFromForm(supplier.getId(),invoiceField.getText(),medicine.getId(),
                    quantityField.getText(),costField.getText(),user.username);
            load();
            statusLabel.setText("Stock received. Purchase record #"+id);
            NotificationDialog.success("Stock received. Purchase record #"+id,"Stock received");
            invoiceField.clear();costField.clear();quantityField.setText("1");
        }catch(IllegalArgumentException error){
            statusLabel.setText(error.getMessage());
            NotificationDialog.warning(error.getMessage(),"Check purchase details");
        }catch(Exception error){
            AppLogger.error("Receive stock",error);
            statusLabel.setText("The purchasing operation failed. Please try again.");
            NotificationDialog.error("The purchasing operation failed. Please try again.","Operation failed");
        }
    }
}