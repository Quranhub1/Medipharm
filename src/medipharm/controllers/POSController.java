package medipharm.controllers;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.concurrent.Worker;
import javafx.scene.Node;
import javafx.scene.web.WebView;
import javafx.stage.Screen;
import javafx.stage.FileChooser;
import javafx.application.Platform;
import java.io.File;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import javafx.print.PrinterJob;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.SimpleObjectProperty;
import medipharm.services.InventoryService;
import medipharm.models.*;
import medipharm.services.SalesService;
import medipharm.services.PharmacyBrandingService;
import medipharm.util.AppLogger;
import medipharm.util.DominoLoading;
import medipharm.util.NotificationDialog;
import medipharm.util.BarcodeImageDecoder;
import java.util.*;

public class POSController implements UserAwareController {
    @FXML private TextField searchField,barcodeField,quantityField,discountField,paidField;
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
    private long medicineSearchSequence;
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
        barcodeField.setOnAction(event -> handleBarcodeScan());
        loadMedicines();updateTotals();
        Platform.runLater(() -> barcodeField.requestFocus());
    }
    @FXML private void handleSearch(){loadMedicines();}
    /** USB and infrared barcode scanners commonly emulate a keyboard and append Enter. */
    @FXML private void handleBarcodeScan() {
        String code = barcodeField.getText() == null ? "" : barcodeField.getText().trim();
        if (code.isEmpty()) return;
        try {
            List<Medicine> matches = InventoryService.findByBarcode(code);
            List<Medicine> eligible = matches.stream().filter(this::isEligibleBatch).toList();
            if (eligible.isEmpty()) {
                statusLabel.setText("No unexpired stock batch is registered for barcode " + code + ".");
                NotificationDialog.warning("No unexpired stock batch is registered for barcode " + code
                        + ". Check the barcode in Inventory.", "Barcode not found");
                return;
            }
            long distinctProducts = eligible.stream().map(m -> Objects.toString(m.getName(),"").trim().toLowerCase(Locale.ROOT)
                    + "|" + Objects.toString(m.getStrength(),"").trim().toLowerCase(Locale.ROOT)
                    + "|" + Objects.toString(m.getDosageForm(),"").trim().toLowerCase(Locale.ROOT)).distinct().count();
            if (distinctProducts > 1) {
                medicineTable.setItems(FXCollections.observableArrayList(eligible));
                statusLabel.setText("This barcode is assigned to multiple products. Select the correct medicine.");
                return;
            }
            medicineTable.setItems(FXCollections.observableArrayList(eligible));
            medicineTable.getSelectionModel().select(eligible.get(0));
            medicineTable.scrollTo(eligible.get(0));
            quantityField.setText("1");
            handleAdd();
            barcodeField.clear();
            barcodeField.requestFocus();
        } catch (Exception error) {
            AppLogger.error("Resolve POS barcode scan", error);
            statusLabel.setText("Barcode lookup failed. Verify the barcode and try again.");
        }
    }

    @FXML private void handleDecodeBarcodeImage() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Open medicine barcode image");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Barcode images", "*.png", "*.jpg", "*.jpeg", "*.bmp", "*.gif"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        File selected = chooser.showOpenDialog(barcodeField.getScene().getWindow());
        if (selected == null) return;
        try {
            String decoded = BarcodeImageDecoder.decode(selected.toPath());
            barcodeField.setText(decoded);
            handleBarcodeScan();
        } catch (com.google.zxing.NotFoundException error) {
            NotificationDialog.warning("No supported barcode was detected in that image.", "Barcode not detected");
        } catch (Exception error) {
            AppLogger.error("Decode POS barcode image", error);
            NotificationDialog.error("Could not decode the selected barcode image.", "Barcode decoding failed");
        }
    }

    private boolean isEligibleBatch(Medicine medicine) {
        if (medicine == null || medicine.getStock() <= 0
                || medicine.getExpiry() == null || medicine.getExpiry().isBlank()) return false;
        try {
            return !LocalDate.parse(medicine.getExpiry().trim()).isBefore(LocalDate.now());
        } catch (DateTimeParseException invalid) {
            return false;
        }
    }

    private void loadMedicines(){
        final String query = searchField.getText() == null ? "" : searchField.getText().trim();
        final long request = ++medicineSearchSequence;
        DominoLoading.run(medicineTable, "Searching available medicines...",
                () -> InventoryService.search(query),
                medicines -> {
                    if (request != medicineSearchSequence) return;
                    medicineTable.setItems(FXCollections.observableArrayList(medicines));
                    statusLabel.setText(medicines.size()+" medicine(s) found.");
                },
                error -> {
                    if (request != medicineSearchSequence) return;
                    AppLogger.error("POS medicine search",error);
                    statusLabel.setText("The POS operation failed. Please check the details and try again.");
                });
    }
    @FXML private void handleAdd(){
        try{
            Medicine medicine=medicineTable.getSelectionModel().getSelectedItem();
            SaleLine old = null;
            if (medicine != null) {
                for (SaleLine line : cart) {
                    if (SalesService.sameFefoProduct(line.getMedicineId(), medicine.getId())) {
                        old = line;
                        break;
                    }
                }
            }
            int existing=old==null?0:old.getQuantity();
            SaleLine updated=SalesService.addFefoCartLine(medicine,quantityField.getText(),existing);
            if(old!=null)cart.remove(old);
            cart.add(updated);
            updateTotals();
            statusLabel.setText("Added "+medicine.getName()+" to cart.");
        }catch(IllegalArgumentException error){
            statusLabel.setText(error.getMessage());
            NotificationDialog.warning(error.getMessage(),"Check cart item");
        }catch(Exception error){
            AppLogger.error("Add medicine to POS cart",error);
            statusLabel.setText("The POS operation failed. Please try again.");
        }
    }
    @FXML private void handleRemove(){SaleLine line=cartTable.getSelectionModel().getSelectedItem();if(line!=null){cart.remove(line);updateTotals();}}
    @FXML private void handleClear(){cart.clear();discountField.setText("0");paidField.setText("0");updateTotals();statusLabel.setText("Cart cleared.");}
    @FXML private void handlePaymentMethod(){updateTotals();}
    @FXML private void handleCheckout() {
        if (user == null) {
            statusLabel.setText("Checkout failed: No authenticated cashier session.");
            NotificationDialog.error("No authenticated cashier session.", "Checkout failed");
            return;
        }

        final double discount;
        final double paid;
        try {
            discount = SalesService.parseAmount(discountField.getText(), "Discount");
            paid = SalesService.parseAmount(paidField.getText(), "Amount paid");
        } catch (Exception e) {
            AppLogger.error("Validate POS checkout amounts", e);
            statusLabel.setText("Checkout failed: " + describeError(e));
            NotificationDialog.error("Checkout failed: " + describeError(e), "Checkout failed");
            return;
        }

        List<SaleLine> cartSnapshot = new ArrayList<>(cart);
        final List<SaleLine> soldItems;
        final SalesService.CheckoutResult result;
        try {
            soldItems = SalesService.allocateCartFEFO(cartSnapshot);
            var checkout = SalesService.checkoutResult(user, soldItems, discount, paid, paymentMethodBox.getValue());
            if (!checkout.isSuccess()) {
                statusLabel.setText("Checkout failed: " + checkout.message());
                if (checkout.errorKind() == medipharm.services.ServiceResult.ErrorKind.VALIDATION) {
                    NotificationDialog.warning(checkout.message(), "Check checkout details");
                } else {
                    NotificationDialog.error(checkout.message(), "Checkout failed");
                }
                return;
            }
            result = checkout.value();
        } catch (Exception e) {
            AppLogger.error("Commit POS checkout transaction", e);
            statusLabel.setText("Checkout failed: " + describeError(e));
            NotificationDialog.error("Checkout failed: " + describeError(e), "Checkout failed");
            return;
        }

        // The transaction has committed. Never report a receipt/preview problem as a
        // failed checkout, otherwise the cashier may submit the same sale twice.
        cart.clear();
        loadMedicines();
        updateTotals();
        statusLabel.setText("Sale completed. Receipt " + result.receiptNo());

        // Render directly from the immutable checkout snapshot. Do not perform a
        // second database read to produce the customer's receipt after the sale commits.
        final String formattedReceipt;
        try {
            formattedReceipt = buildDesignedReceipt(result, soldItems);
        } catch (Exception receiptError) {
            AppLogger.error("Build POS receipt after committed checkout", receiptError);
            statusLabel.setText("Sale completed (" + result.receiptNo()
                    + "), but the designed receipt could not be prepared. Showing receipt details.");
            showPlainReceipt(result, soldItems);
            NotificationDialog.warning("The sale was completed. A text receipt was opened because the designed preview could not be prepared.",
                    "Receipt preview fallback");
            return;
        }

        // Open the receipt preview immediately after the sale commits. The cashier
        // can print it or close it; preview failures fall back to the system browser.
        showReceipt(formattedReceipt, () -> openFormattedReceiptInBrowser(
                formattedReceipt, result, soldItems));
        NotificationDialog.success("Sale completed. Receipt " + result.receiptNo(), "Sale completed");
    }

    private String describeError(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        if (root instanceof IllegalArgumentException && message != null && !message.isBlank()) return message;
        return "An unexpected error occurred. Please try again.";
    }

    private String buildDesignedReceipt(SalesService.CheckoutResult result,
                                          List<SaleLine> soldItems) {
        StringBuilder rows = new StringBuilder();
        for (SaleLine line : soldItems) {
            rows.append("<tr><td><strong>").append(escapeReceiptHtml(line.getMedicineName()))
                    .append("</strong><div class='muted'>")
                    .append(escapeReceiptHtml(Objects.toString(line.getStrength(), "")))
                    .append("</div><div class='muted'>Batch: ")
                    .append(escapeReceiptHtml(Objects.toString(line.getBatch(), "")))
                    .append("</div></td><td class='number'>").append(line.getQuantity())
                    .append("</td><td class='number'>").append(money(line.getUnitPrice()))
                    .append("</td><td class='number'>").append(money(line.getLineTotal()))
                    .append("</td></tr>");
        }
        PharmacyBrandingService.Branding branding;
        try {
            branding = PharmacyBrandingService.getBranding();
        } catch (Exception e) {
            throw new IllegalStateException("Could not load pharmacy identity for receipt.", e);
        }
        String logoUri = branding.logoDataUri();
        String logoMarkup = logoUri.isBlank()
                ? "<div class='brand-mark'>P</div>"
                : "<img class='logo' src='" + logoUri + "' alt='" + escapeReceiptHtml(branding.pharmacyName()) + " logo'>";
        String cashier = user == null ? "" : user.username;
        String date = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm:ss"));

        // Use named tokens rather than String.formatted(): CSS contains literal
        // percentage values and must never be parsed as Java format directives.
        return """
                <!DOCTYPE html><html lang="en"><head><meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>@@PHARMACY_NAME@@ Receipt @@RECEIPT_NO@@</title><style>
                @page{size:A4;margin:14mm}*{box-sizing:border-box}
                body{margin:0;padding:24px;background:#eef2f7;color:#172b4d;font-family:Arial,Helvetica,sans-serif}
                .receipt{max-width:760px;margin:0 auto;padding:38px 42px;background:#fff;border:1px solid #e1e7ef;border-radius:12px}
                .header{display:flex;align-items:center;gap:18px;padding-bottom:22px;border-bottom:3px solid #145da0}
                .logo{width:94px;height:76px;object-fit:contain}.brand-mark{width:70px;height:70px;display:grid;place-items:center;border-radius:14px;background:#145da0;color:#fff;font-size:38px;font-weight:800}
                h1{margin:0;color:#145da0;font-size:27px;letter-spacing:2px}.tagline{margin-top:6px;color:#64748b;font-size:11px;letter-spacing:1.7px}
                .receipt-title{margin:25px 0 16px;text-align:center;font-size:16px;font-weight:800;letter-spacing:2px}
                .meta{display:grid;grid-template-columns:1fr 1fr;gap:12px 24px;padding:16px;background:#f5f8fc;border-radius:8px;font-size:12px}
                .meta span{color:#64748b}.meta strong{display:block;margin-top:4px;color:#172b4d;overflow-wrap:anywhere}
                table{width:100%;margin-top:24px;border-collapse:collapse;font-size:12px}th{padding:12px 9px;background:#145da0;color:#fff;text-align:left}
                td{padding:13px 9px;border-bottom:1px solid #e8edf3;vertical-align:top}.number{text-align:right;white-space:nowrap}
                .muted{margin-top:3px;color:#718096;font-size:10px}.totals{width:310px;max-width:100%;margin:20px 0 0 auto;font-size:12px}
                .total-row{display:flex;justify-content:space-between;gap:20px;padding:7px 0}
                .grand-total{margin-top:6px;padding:13px 11px;background:#eaf2fb;color:#145da0;font-size:17px;font-weight:800;border-radius:6px}
                .payment{margin-top:20px;padding-top:14px;border-top:1px dashed #cbd5e1;font-size:12px}
                .footer{margin-top:30px;padding-top:17px;border-top:1px solid #e8edf3;text-align:center;color:#64748b;font-size:11px;line-height:1.8}
                @media print{body{padding:0;background:#fff}.receipt{max-width:none;padding:0;border:0;border-radius:0}}
                </style></head><body><main class="receipt"><header class="header">
                @@LOGO_MARKUP@@<div><h1>@@PHARMACY_NAME@@</h1><div class="tagline">@@PHARMACY_MOTTO@@</div></div>
                </header><div class="receipt-title">SALES RECEIPT</div><section class="meta">
                <div><span>Receipt number</span><strong>@@RECEIPT_NO@@</strong></div><div><span>Date and time</span><strong>@@CREATED_AT@@</strong></div>
                <div><span>Cashier</span><strong>@@CASHIER@@</strong></div><div><span>Payment method</span><strong>@@PAYMENT_METHOD@@</strong></div>
                </section><table><thead><tr><th>Medicine / Description</th><th class="number">Qty</th>
                <th class="number">Unit price</th><th class="number">Amount</th></tr></thead><tbody>@@ITEM_ROWS@@</tbody></table>
                <section class="totals"><div class="total-row"><span>Subtotal</span><strong>@@SUBTOTAL@@</strong></div>
                <div class="total-row"><span>Discount</span><strong>@@DISCOUNT@@</strong></div>
                <div class="total-row grand-total"><span>TOTAL</span><strong>@@TOTAL@@</strong></div></section>
                <section class="payment"><div class="total-row"><span>Amount paid</span><strong>@@AMOUNT_PAID@@</strong></div>
                <div class="total-row"><span>Change due</span><strong>@@CHANGE_DUE@@</strong></div></section>
                <footer class="footer"><strong>Thank you for choosing @@PHARMACY_NAME@@.</strong><br>
                Please keep this receipt for your records.<br>Medicines should be used as directed by a qualified healthcare professional.</footer>
                </main></body></html>
                """
                .replace("@@RECEIPT_NO@@", escapeReceiptHtml(result.receiptNo()))
                .replace("@@PHARMACY_NAME@@", escapeReceiptHtml(branding.pharmacyName()))
                .replace("@@PHARMACY_MOTTO@@", escapeReceiptHtml(branding.motto()))
                .replace("@@LOGO_MARKUP@@", logoMarkup.isBlank()
                        ? "<div class='brand-mark'>P</div>" : logoMarkup)
                .replace("@@CREATED_AT@@", escapeReceiptHtml(date))
                .replace("@@CASHIER@@", escapeReceiptHtml(cashier))
                .replace("@@PAYMENT_METHOD@@", escapeReceiptHtml(Objects.toString(paymentMethodBox.getValue(), "")))
                .replace("@@ITEM_ROWS@@", rows.toString())
                .replace("@@SUBTOTAL@@", money(result.subtotal()))
                .replace("@@DISCOUNT@@", money(result.discount()))
                .replace("@@TOTAL@@", money(result.total()))
                .replace("@@AMOUNT_PAID@@", money(result.paid()))
                .replace("@@CHANGE_DUE@@", money(result.change()));
    }

    private String pharmacyName() {
        try {
            return PharmacyBrandingService.getBranding().pharmacyName();
        } catch (Exception e) {
            AppLogger.error("Load pharmacy name for receipt fallback", e);
            return "MEDIPHARM";
        }
    }

    private String pharmacyMotto() {
        try {
            return PharmacyBrandingService.getBranding().motto();
        } catch (Exception e) {
            AppLogger.error("Load pharmacy motto for receipt fallback", e);
            return "PHARMACY MANAGEMENT SYSTEM";
        }
    }

    private String money(double value) {
        return String.format(Locale.ROOT, "%,.2f", value);
    }

    private String escapeReceiptHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;")
                .replace("'", "&#39;");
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
            AppLogger.error("Open designed receipt in system browser", browserError);
            statusLabel.setText("Designed receipt preview and browser opening failed: "
                    + describeError(browserError) + ". Showing text fallback.");
            showPlainReceipt(result, soldItems);
        }
    }

    private void showPlainReceipt(SalesService.CheckoutResult result, List<SaleLine> soldItems) {
        StringBuilder text = new StringBuilder();
        text.append(pharmacyName() + " - SALES RECEIPT\n" + pharmacyMotto() + "\n")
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
                .append("\n\nThank you for choosing ").append(pharmacyName()).append(".");

        TextArea area = new TextArea(text.toString());
        area.setEditable(false);
        area.setWrapText(false);
        area.setPrefColumnCount(76);
        area.setPrefRowCount(Math.min(32, Math.max(16, soldItems.size() + 12)));
        ButtonType print = new ButtonType("PRINT", ButtonBar.ButtonData.OTHER);
        ButtonType close = new ButtonType("CLOSE", ButtonBar.ButtonData.CANCEL_CLOSE);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(pharmacyName() + " - Receipt fallback");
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
    private void updateTotals(){
        try{
            SalesService.CartTotals totals=SalesService.previewFefoTotals(cart,discountField.getText(),paidField.getText());
            subtotalLabel.setText(String.format(Locale.ROOT,"%.2f",totals.subtotal()));
            totalLabel.setText(String.format(Locale.ROOT,"%.2f",totals.total()));
            changeLabel.setText(String.format(Locale.ROOT,"%.2f",totals.change()));
        }catch(Exception invalidInput){
            subtotalLabel.setText("—");totalLabel.setText("—");changeLabel.setText("—");
        }
    }

    /** Keep the preview dialog inside the usable desktop area; WebView scrolls long receipts. */
    private void fitReceiptPreview(Dialog<ButtonType> dialog, WebView webView) {
        javafx.geometry.Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double dialogWidth = Math.min(760, bounds.getWidth() * 0.92);
        double dialogHeight = Math.min(900, bounds.getHeight() * 0.88);
        webView.setPrefSize(Math.max(280, dialogWidth - 36), Math.max(220, dialogHeight - 105));
        webView.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        dialog.getDialogPane().setPrefSize(dialogWidth, dialogHeight);
        dialog.getDialogPane().setMaxSize(dialogWidth, dialogHeight);
        dialog.setResizable(true);
    }

    private void showReceipt(String receipt, Runnable onPreviewFailure) {
        WebView webView = new WebView();
        webView.setMinSize(0, 0);
        ButtonType print = new ButtonType("PRINT", ButtonBar.ButtonData.OTHER);
        ButtonType close = new ButtonType("CLOSE", ButtonBar.ButtonData.CANCEL_CLOSE);

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(pharmacyName() + " - Pharmacy Sales Receipt");
        dialog.getDialogPane().getButtonTypes().addAll(print, close);
        dialog.getDialogPane().setContent(webView);
        fitReceiptPreview(dialog, webView);

        Node printButton = dialog.getDialogPane().lookupButton(print);
        printButton.setDisable(true);
        webView.getEngine().getLoadWorker().stateProperty().addListener(
                (observable, oldState, newState) -> {
                    if (newState == Worker.State.SUCCEEDED) {
                        printButton.setDisable(false);
                    } else if (newState == Worker.State.FAILED) {
                        AppLogger.error("Render POS receipt in JavaFX WebView", webView.getEngine().getLoadWorker().getException());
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
                        AppLogger.error("Print POS receipt", e);
                        job.cancelJob();
                        statusLabel.setText("The POS operation failed. Please check the details and try again.");
                    }
                } else {
                    job.cancelJob();
                }
            }
        });
    }
}