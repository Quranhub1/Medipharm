package medipharm.controllers;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.concurrent.Worker;
import javafx.scene.Node;
import javafx.scene.web.WebView;
import javafx.print.PrinterJob;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.SimpleObjectProperty;
import medipharm.database.MedicineDAO;
import medipharm.models.*;
import medipharm.services.SalesService;
import java.util.*;

public class POSController implements UserAwareController {
    @FXML private TextField searchField,quantityField,discountField,paidField;
    @FXML private TableView<Medicine> medicineTable;
    @FXML private TableColumn<Medicine,String> medicineNameColumn,medicineStrengthColumn,medicineBatchColumn;
    @FXML private TableColumn<Medicine,Integer> medicineStockColumn;
    @FXML private TableColumn<Medicine,Number> medicinePriceColumn;
    @FXML private TableView<SaleLine> cartTable;
    @FXML private TableColumn<SaleLine,String> cartMedicineColumn;
    @FXML private TableColumn<SaleLine,Number> cartQuantityColumn,cartPriceColumn,cartTotalColumn;
    @FXML private ComboBox<String> paymentMethodBox;
    @FXML private Label subtotalLabel,totalLabel,changeLabel,statusLabel;
    private final ObservableList<SaleLine> cart=FXCollections.observableArrayList();
    private User user;
    @Override public void setUser(User user){this.user=user;}
    @FXML public void initialize(){
        medicineNameColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().getName()));medicineStrengthColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().getStrength()));medicineBatchColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().getBatch()));medicineStockColumn.setCellValueFactory(c->new SimpleObjectProperty<>(c.getValue().getStock()));medicinePriceColumn.setCellValueFactory(c->new SimpleObjectProperty<>(c.getValue().getPrice()));
        cartMedicineColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().getMedicineName()+" "+Objects.toString(c.getValue().getStrength(),"")));cartQuantityColumn.setCellValueFactory(c->new SimpleObjectProperty<>(c.getValue().getQuantity()));cartPriceColumn.setCellValueFactory(c->new SimpleObjectProperty<>(c.getValue().getUnitPrice()));cartTotalColumn.setCellValueFactory(c->new SimpleObjectProperty<>(c.getValue().getLineTotal()));
        cartTable.setItems(cart);
        paymentMethodBox.setItems(FXCollections.observableArrayList("CASH","CARD","BANK TRANSFER"));
        paymentMethodBox.setPromptText("Select payment method");
        paymentMethodBox.setVisibleRowCount(3);
        paymentMethodBox.getSelectionModel().select("CASH");
        quantityField.setText("1");discountField.setText("0");paidField.setText("0");
        discountField.textProperty().addListener((o,a,b)->updateTotals());paidField.textProperty().addListener((o,a,b)->updateTotals());
        loadMedicines();updateTotals();
    }
    @FXML private void handleSearch(){loadMedicines();}
    private void loadMedicines(){try{medicineTable.setItems(FXCollections.observableArrayList(MedicineDAO.searchMedicine(searchField.getText())));statusLabel.setText(medicineTable.getItems().size()+" medicine(s) found.");}catch(Exception e){statusLabel.setText("Medicine search failed: "+e.getMessage());}}
    @FXML private void handleAdd(){try{Medicine m=medicineTable.getSelectionModel().getSelectedItem();if(m==null)throw new IllegalArgumentException("Select a medicine from the search results.");int q=Integer.parseInt(quantityField.getText().trim());if(q<=0)throw new IllegalArgumentException("Quantity must be positive.");int existing=cart.stream().filter(x->x.getMedicineId()==m.getId()).mapToInt(SaleLine::getQuantity).sum();if(existing+q>m.getStock())throw new IllegalArgumentException("Requested quantity exceeds available stock ("+m.getStock()+").");SaleLine old=cart.stream().filter(x->x.getMedicineId()==m.getId()).findFirst().orElse(null);if(old!=null){cart.remove(old);q+=old.getQuantity();}cart.add(new SaleLine(m.getId(),m.getName(),m.getStrength(),m.getBatch(),q,m.getPrice()));updateTotals();statusLabel.setText("Added "+m.getName()+" to cart.");}catch(Exception e){statusLabel.setText("Cannot add item: "+e.getMessage());}}
    @FXML private void handleRemove(){SaleLine line=cartTable.getSelectionModel().getSelectedItem();if(line!=null){cart.remove(line);updateTotals();}}
    @FXML private void handleClear(){cart.clear();discountField.setText("0");paidField.setText("0");updateTotals();statusLabel.setText("Cart cleared.");}
    @FXML private void handlePaymentMethod(){updateTotals();}
    @FXML private void handleCheckout() {
        if (user == null) {
            statusLabel.setText("Checkout failed: No authenticated cashier session.");
            return;
        }

        final double discount;
        final double paid;
        try {
            discount = parseMoney(discountField.getText(), "Discount");
            paid = parseMoney(paidField.getText(), "Amount paid");
        } catch (Exception e) {
            statusLabel.setText("Checkout failed: " + describeError(e));
            return;
        }

        List<SaleLine> soldItems = new ArrayList<>(cart);
        final SalesService.CheckoutResult result;
        try {
            result = SalesService.checkout(user, soldItems, discount, paid, paymentMethodBox.getValue());
        } catch (Exception e) {
            statusLabel.setText("Checkout failed: " + describeError(e));
            return;
        }

        // The transaction has committed. Never report a receipt/preview problem as a
        // failed checkout, otherwise the cashier may submit the same sale twice.
        cart.clear();
        loadMedicines();
        updateTotals();
        statusLabel.setText("Sale completed. Receipt " + result.receiptNo());

        try {
            String formattedReceipt = SalesService.receipt(result.saleId());
            showReceipt(formattedReceipt, () -> openFormattedReceiptInBrowser(
                    formattedReceipt, result, soldItems));
        } catch (Exception e) {
            statusLabel.setText("Sale completed (" + result.receiptNo()
                    + "), but the designed receipt could not be generated: " + describeError(e));
            showPlainReceipt(result, soldItems);
        }
    }

    private String describeError(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        return root.getClass().getSimpleName()
                + (message == null || message.isBlank() ? "" : ": " + message);
    }

    /**
     * Preserve the fully designed HTML receipt when JavaFX WebView/WebKit is
     * unavailable or fails to render. The system browser renders the same HTML
     * (including branding, logo, table and styling); plain text is last resort.
     */
    private void openFormattedReceiptInBrowser(String html,
                                                SalesService.CheckoutResult result,
                                                List<SaleLine> soldItems) {
        try {
            if (!java.awt.Desktop.isDesktopSupported()
                    || !java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                throw new IllegalStateException("No default browser is available.");
            }
            java.nio.file.Path receiptFile = java.nio.file.Files.createTempFile(
                    "medipharm-receipt-", ".html");
            java.nio.file.Files.writeString(receiptFile, html, java.nio.charset.StandardCharsets.UTF_8);
            java.awt.Desktop.getDesktop().browse(receiptFile.toUri());
            statusLabel.setText("Sale completed (" + result.receiptNo()
                    + "). The original designed receipt was opened in your browser.");
        } catch (Exception browserError) {
            statusLabel.setText("Designed receipt preview and browser opening failed: "
                    + describeError(browserError) + ". Showing text fallback.");
            showPlainReceipt(result, soldItems);
        }
    }

    private void showPlainReceipt(SalesService.CheckoutResult result, List<SaleLine> soldItems) {
        StringBuilder text = new StringBuilder();
        text.append("MEDIPHARM - SALES RECEIPT\n")
                .append("Receipt: ").append(result.receiptNo()).append('\n')
                .append("Cashier: ").append(user == null ? "" : user.username).append('\n')
                .append("Date: ").append(java.time.LocalDateTime.now()).append("\n\n")
                .append(String.format(Locale.ROOT, "%-28s %5s %12s %12s%n",
                        "MEDICINE", "QTY", "PRICE", "TOTAL"));
        for (SaleLine line : soldItems) {
            String name = line.getMedicineName();
            if (name.length() > 28) name = name.substring(0, 28);
            text.append(String.format(Locale.ROOT, "%-28s %5d %12.2f %12.2f%n",
                    name, line.getQuantity(), line.getUnitPrice(), line.getLineTotal()));
        }
        text.append("\nSubtotal: ").append(String.format(Locale.ROOT, "%.2f", result.subtotal()))
                .append("\nDiscount: ").append(String.format(Locale.ROOT, "%.2f", result.discount()))
                .append("\nTOTAL: ").append(String.format(Locale.ROOT, "%.2f", result.total()))
                .append("\nPaid: ").append(String.format(Locale.ROOT, "%.2f", result.paid()))
                .append("\nChange: ").append(String.format(Locale.ROOT, "%.2f", result.change()))
                .append("\nPayment: ").append(paymentMethodBox.getValue())
                .append("\n\nThank you for choosing MEDIPHARM.");

        TextArea area = new TextArea(text.toString());
        area.setEditable(false);
        area.setWrapText(false);
        area.setPrefColumnCount(76);
        area.setPrefRowCount(Math.min(32, Math.max(16, soldItems.size() + 12)));
        ButtonType print = new ButtonType("PRINT", ButtonBar.ButtonData.OTHER);
        ButtonType close = new ButtonType("CLOSE", ButtonBar.ButtonData.CANCEL_CLOSE);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("MEDIPHARM - Receipt fallback");
        dialog.getDialogPane().getButtonTypes().addAll(print, close);
        dialog.getDialogPane().setContent(area);
        dialog.showAndWait().ifPresent(choice -> {
            if (choice == print) {
                PrinterJob job = PrinterJob.createPrinterJob();
                if (job != null && job.showPrintDialog(dialog.getDialogPane().getScene().getWindow())) {
                    if (job.printPage(area)) job.endJob();
                    else job.cancelJob();
                } else if (job != null) {
                    job.cancelJob();
                }
            }
        });
    }
    private void updateTotals(){double subtotal=cart.stream().mapToDouble(SaleLine::getLineTotal).sum(),discount=0,paid=0;try{discount=discountField.getText().isBlank()?0:Double.parseDouble(discountField.getText());}catch(Exception ignored){}try{paid=paidField.getText().isBlank()?0:Double.parseDouble(paidField.getText());}catch(Exception ignored){}double total=Math.max(0,subtotal-discount);subtotalLabel.setText(String.format(Locale.ROOT,"%.2f",subtotal));totalLabel.setText(String.format(Locale.ROOT,"%.2f",total));changeLabel.setText(String.format(Locale.ROOT,"%.2f",Math.max(0,paid-total)));}
    private double parseMoney(String value,String field){try{double n=Double.parseDouble(value.trim());if(!Double.isFinite(n)||n<0)throw new NumberFormatException();return n;}catch(Exception e){throw new IllegalArgumentException(field+" must be a valid non-negative amount.");}}
    private void showReceipt(String receipt, Runnable onPreviewFailure) {
        WebView webView = new WebView();
        webView.setPrefSize(720, 820);
        ButtonType print = new ButtonType("PRINT", ButtonBar.ButtonData.OTHER);
        ButtonType close = new ButtonType("CLOSE", ButtonBar.ButtonData.CANCEL_CLOSE);

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("MEDIPHARM - Pharmacy Sales Receipt");
        dialog.getDialogPane().getButtonTypes().addAll(print, close);
        dialog.getDialogPane().setContent(webView);
        dialog.getDialogPane().setPrefSize(760, 900);

        Node printButton = dialog.getDialogPane().lookupButton(print);
        printButton.setDisable(true);
        webView.getEngine().getLoadWorker().stateProperty().addListener(
                (observable, oldState, newState) -> {
                    if (newState == Worker.State.SUCCEEDED) {
                        printButton.setDisable(false);
                    } else if (newState == Worker.State.FAILED) {
                        statusLabel.setText("Sale completed, but the formatted receipt preview failed. Opening the printable fallback.");
                        dialog.close();
                        javafx.application.Platform.runLater(onPreviewFailure);
                    }
                }
        );
        webView.getEngine().loadContent(receipt, "text/html");

        dialog.showAndWait().ifPresent(choice -> {
            if (choice == print) {
                PrinterJob job = PrinterJob.createPrinterJob();
                if (job == null) {
                    statusLabel.setText("Could not initialize the printer.");
                    return;
                }
                if (job.showPrintDialog(dialog.getDialogPane().getScene().getWindow())) {
                    try {
                        webView.getEngine().print(job);
                        job.endJob();
                        statusLabel.setText("Receipt sent to printer.");
                    } catch (Exception e) {
                        job.cancelJob();
                        statusLabel.setText("Receipt printing failed: " + e.getMessage());
                    }
                } else {
                    job.cancelJob();
                }
            }
        });
    }
}