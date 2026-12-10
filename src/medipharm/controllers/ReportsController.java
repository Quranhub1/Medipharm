package medipharm.controllers;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.web.WebView;
import javafx.stage.Screen;
import javafx.concurrent.Worker;
import javafx.print.PrinterJob;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.SimpleObjectProperty;
import medipharm.services.ReportsService;
import medipharm.models.*;
import medipharm.services.SalesService;
import medipharm.services.UncostedTransactionService;
import medipharm.util.Money;
import medipharm.services.PharmacyBrandingService;
import medipharm.util.AppLogger;
import medipharm.util.DominoLoading;
import medipharm.util.NotificationDialog;
import java.awt.Desktop;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import java.time.LocalDate;
import java.util.*;

public class ReportsController implements UserAwareController {
    @FXML private DatePicker fromDate,toDate;
    @FXML private Label revenueLabel,countLabel,purchasesLabel,dispensingLabel,dispenseCountLabel,stockValueLabel,statusLabel;
    @FXML private Label salesCostLabel,salesProfitLabel,dispensingCostLabel,dispensingProfitLabel,grossProfitLabel,uncostedTransactionsLabel,uncostedRevenueLabel,unknownStockUnitsLabel;
    @FXML private TableView<SalesService.SaleRecord> salesTable;
    @FXML private TableColumn<SalesService.SaleRecord,String> receiptColumn,cashierColumn,paymentColumn,statusColumn,dateColumn;
    @FXML private TableColumn<SalesService.SaleRecord,Number> totalColumn;
    @FXML private Button printReceiptButton;
    private User user;

    @Override public void setUser(User user){this.user=user;refresh();}

    @FXML public void initialize(){
        fromDate.setValue(LocalDate.now().withDayOfMonth(1));
        toDate.setValue(LocalDate.now());
        receiptColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().receiptNo()));
        cashierColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().cashier()));
        paymentColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().paymentMethod()));
        statusColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().status()));
        dateColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().createdAt()));
        totalColumn.setCellValueFactory(c->new SimpleObjectProperty<>(c.getValue().total()));
        printReceiptButton.disableProperty().bind(salesTable.getSelectionModel().selectedItemProperty().isNull());
    }

    @FXML private void handleRefresh(){refresh();}

    @FXML private void handleReviewUnknownCosts() {
        if (user == null || user.role == null || !user.role.equalsIgnoreCase("ADMIN")) {
            NotificationDialog.warning("Only an administrator can review and correct historical transaction costs.",
                    "Access restricted");
            return;
        }
        try {
            List<UncostedTransactionService.Candidate> candidates =
                    UncostedTransactionService.findCandidates();
            if (candidates.isEmpty()) {
                NotificationDialog.success("No historical POS or dispensing lines currently need cost review.",
                        "Cost review");
                return;
            }

            TableView<UncostedTransactionService.Candidate> table = new TableView<>(
                    FXCollections.observableArrayList(candidates));
            table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
            TableColumn<UncostedTransactionService.Candidate,String> source = new TableColumn<>("Source");
            source.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().source().name()));
            TableColumn<UncostedTransactionService.Candidate,String> reference = new TableColumn<>("Reference");
            reference.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().reference()));
            TableColumn<UncostedTransactionService.Candidate,String> medicine = new TableColumn<>("Medicine");
            medicine.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().medicineName()));
            TableColumn<UncostedTransactionService.Candidate,String> batch = new TableColumn<>("Batch");
            batch.setCellValueFactory(c -> new SimpleStringProperty(Objects.toString(c.getValue().batch(), "—")));
            TableColumn<UncostedTransactionService.Candidate,Number> quantity = new TableColumn<>("Qty");
            quantity.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().quantity()));
            TableColumn<UncostedTransactionService.Candidate,String> date = new TableColumn<>("Date");
            date.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().occurredAt()));
            TableColumn<UncostedTransactionService.Candidate,String> suggested = new TableColumn<>("Suggested unit cost");
            suggested.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().suggestedUnitCostCents() == null
                    ? "No purchase match" : money(Money.fromMinorUnits(c.getValue().suggestedUnitCostCents()))));
            table.getColumns().setAll(source, reference, medicine, batch, quantity, date, suggested);
            table.setPrefSize(920, 420);

            ButtonType apply = new ButtonType("REVIEW / APPLY COST", ButtonBar.ButtonData.OK_DONE);
            ButtonType close = new ButtonType("CLOSE", ButtonBar.ButtonData.CANCEL_CLOSE);
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setTitle("Historical transaction cost review");
            dialog.setHeaderText("Select one line. Suggested costs are historical purchase hints, not verified batch costs.");
            dialog.getDialogPane().getButtonTypes().setAll(apply, close);
            dialog.getDialogPane().setContent(table);
            dialog.getDialogPane().setPrefSize(960, 500);
            dialog.showAndWait().ifPresent(choice -> {
                if (choice != apply) return;
                UncostedTransactionService.Candidate selected = table.getSelectionModel().getSelectedItem();
                if (selected == null) {
                    NotificationDialog.warning("Select a transaction line to review.", "No line selected");
                    return;
                }
                String initial = selected.suggestedUnitCostCents() == null ? ""
                        : String.format(Locale.ROOT, "%.2f",
                        Money.fromMinorUnits(selected.suggestedUnitCostCents()));
                TextInputDialog costDialog = new TextInputDialog(initial);
                costDialog.setTitle("Confirm historical unit cost");
                costDialog.setHeaderText("Enter the verified unit cost for " + selected.reference()
                        + " — " + selected.medicineName());
                costDialog.setContentText("Unit cost (currency amount):");
                costDialog.showAndWait().ifPresent(value -> {
                    try {
                        long cents = Money.toMinorUnits(value);
                        UncostedTransactionService.applyReviewedCost(
                                selected.source(), selected.lineId(), cents, user);
                        NotificationDialog.success("The reviewed cost was saved and recorded in the audit log.",
                                "Historical cost corrected");
                        refresh();
                    } catch (Exception error) {
                        AppLogger.error("Apply reviewed historical transaction cost", error);
                        NotificationDialog.error(error instanceof IllegalArgumentException
                                ? error.getMessage() : "The cost correction failed. Refresh and try again.",
                                "Cost correction failed");
                    }
                });
            });
        } catch (Exception error) {
            AppLogger.error("Load historical transaction cost review queue", error);
            NotificationDialog.error("The historical cost review queue could not be loaded.",
                    "Cost review unavailable");
        }
    }

    @FXML private void handlePrintReceipt(){
        SalesService.SaleRecord selected=salesTable.getSelectionModel().getSelectedItem();
        if(selected==null){statusLabel.setText("Select a sales transaction before printing its receipt.");return;}
        try{
            String receiptHtml=SalesService.receipt(selected.id());
            showHistoricalReceipt(receiptHtml,selected);
        }catch(Exception e){
            AppLogger.error("Retrieve historical receipt for reprinting",e);
            statusLabel.setText("Could not retrieve receipt "+selected.receiptNo()+": "+describeError(e));
            NotificationDialog.error("Could not retrieve the selected receipt.\n"+describeError(e), "Receipt retrieval failed");
        }
    }

    private void showHistoricalReceipt(String html,SalesService.SaleRecord sale){
        WebView webView=new WebView();
        webView.setMinSize(0, 0);
        ButtonType print=new ButtonType("PRINT",ButtonBar.ButtonData.OTHER);
        ButtonType close=new ButtonType("CLOSE",ButtonBar.ButtonData.CANCEL_CLOSE);
        Dialog<ButtonType> dialog=new Dialog<>();
        dialog.setTitle(pharmacyName()+" - Reprint Receipt "+sale.receiptNo());
        dialog.getDialogPane().getButtonTypes().addAll(print,close);
        dialog.getDialogPane().setContent(webView);
        fitReceiptPreview(dialog, webView);
        Node printButton=dialog.getDialogPane().lookupButton(print);
        printButton.setDisable(true);
        final boolean[] failed={false};
        webView.getEngine().getLoadWorker().stateProperty().addListener((observable,oldState,newState)->{
            if(newState==Worker.State.SUCCEEDED){
                printButton.setDisable(false);
                statusLabel.setText("Receipt "+sale.receiptNo()+" is ready to print.");
            }else if(newState==Worker.State.FAILED&&!failed[0]){
                failed[0]=true;
                AppLogger.error("Render historical receipt in JavaFX WebView",webView.getEngine().getLoadWorker().getException());
                dialog.close();
                javafx.application.Platform.runLater(()->openReceiptInBrowser(html,sale));
            }
        });
        webView.getEngine().loadContent(html,"text/html");
        dialog.showAndWait().ifPresent(choice->{
            if(choice==print){
                PrinterJob job=PrinterJob.createPrinterJob();
                if(job==null){statusLabel.setText("Could not initialize the printer.");return;}
                if(job.showPrintDialog(dialog.getDialogPane().getScene().getWindow())){
                    try{
                        webView.getEngine().print(job);
                        if(job.endJob()){statusLabel.setText("Historical receipt "+sale.receiptNo()+" sent to printer.");NotificationDialog.success("Historical receipt "+sale.receiptNo()+" sent to printer.", "Receipt printed");}
                        else statusLabel.setText("The printer did not accept receipt "+sale.receiptNo()+".");
                    }catch(Exception e){
                        AppLogger.error("Print historical receipt",e);
                        job.cancelJob();
                        statusLabel.setText("Receipt printing failed: "+describeError(e));
                    }
                }else job.cancelJob();
            }
        });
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

    private void openReceiptInBrowser(String html,SalesService.SaleRecord sale){
        try{
            if(!Desktop.isDesktopSupported()||!Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
                throw new IllegalStateException("No default browser is available.");
            java.nio.file.Path file=Files.createTempFile("medipharm-reprint-",".html");
            Files.writeString(file,html,StandardCharsets.UTF_8);
            Desktop.getDesktop().browse(file.toUri());
            statusLabel.setText("Receipt "+sale.receiptNo()+" opened in your browser. Use the browser's Print command.");
            NotificationDialog.success("Receipt "+sale.receiptNo()+" opened in your browser. Use the browser Print command.", "Receipt opened");
        }catch(Exception e){
            AppLogger.error("Open historical receipt in system browser",e);
            statusLabel.setText("Receipt preview and browser opening failed: "+describeError(e));
            NotificationDialog.error("Could not open the historical receipt for printing.\n"+describeError(e), "Receipt preview failed");
        }
    }

    private String pharmacyName(){
        try{return PharmacyBrandingService.getBranding().pharmacyName();}
        catch(Exception e){AppLogger.error("Load pharmacy name for receipt preview",e);return "MEDIPHARM";}
    }

    private String describeError(Throwable error){
        Throwable root=error;
        while(root.getCause()!=null&&root.getCause()!=root)root=root.getCause();
        String message=root.getMessage();
        return "The receipt operation failed. Please try again.";
    }

    private void refresh(){
        LocalDate from=fromDate.getValue()==null?LocalDate.now().withDayOfMonth(1):fromDate.getValue();
        LocalDate to=toDate.getValue()==null?LocalDate.now():toDate.getValue();
        DominoLoading.run(salesTable, "Preparing sales and pharmacy reports...",
                () -> ReportsService.load(from,to),
                this::applySummary,
                error -> {
                    if (error instanceof IllegalArgumentException) {
                        statusLabel.setText(error.getMessage());
                    } else {
                        AppLogger.error("Refresh sales and pharmacy reports",error);
                        statusLabel.setText("The report operation failed. Please refresh and try again.");
                    }
                });
    }

    private void applySummary(ReportsService.Summary summary){
        salesTable.setItems(FXCollections.observableArrayList(summary.sales()));
        revenueLabel.setText(String.format(Locale.ROOT,"%.2f",summary.revenue()));
        countLabel.setText(Long.toString(summary.saleCount()));
        purchasesLabel.setText(money(summary.purchaseValue()));
        dispensingLabel.setText(money(summary.dispensingRevenue()));
        dispenseCountLabel.setText(Long.toString(summary.dispensingCount()));
        stockValueLabel.setText(money(summary.stockValue()));
        unknownStockUnitsLabel.setText(Long.toString(summary.unknownStockUnits()));
        SalesService.ProfitSummary profit=summary.profit();
        salesCostLabel.setText(money(profit.salesCostOfGoods()));
        salesProfitLabel.setText(money(profit.salesGrossProfit()));
        dispensingCostLabel.setText(money(profit.dispensingCostOfGoods()));
        dispensingProfitLabel.setText(money(profit.dispensingGrossProfit()));
        grossProfitLabel.setText(money(profit.knownGrossProfit()));
        uncostedTransactionsLabel.setText(Long.toString(profit.uncostedTransactions()));
        uncostedRevenueLabel.setText(money(profit.uncostedRevenue()));
        statusLabel.setText(summary.sales().size()+" POS sale(s). Gross profit includes fully costed POS sales and dispensing only. Uncosted transactions are excluded; purchases are not deducted again because COGS is recognized when stock is sold or dispensed.");
    }

    private String money(double value){return String.format(Locale.ROOT,"%.2f",value);}

}
