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
import medipharm.config.Database;
import medipharm.models.*;
import medipharm.services.SalesService;
import medipharm.services.PharmacyBrandingService;
import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import java.awt.Desktop;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.*;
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
        refresh();
    }

    @FXML private void handleRefresh(){refresh();}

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
        return root.getClass().getSimpleName()+(message==null||message.isBlank()?"":": "+message);
    }

    private void refresh(){
        try{
            LocalDate from=fromDate.getValue()==null?LocalDate.now().withDayOfMonth(1):fromDate.getValue();
            LocalDate to=toDate.getValue()==null?LocalDate.now():toDate.getValue();
            if(to.isBefore(from))throw new IllegalArgumentException("End date cannot be before start date.");
            List<SalesService.SaleRecord> rows=SalesService.salesBetween(from,to);
            salesTable.setItems(FXCollections.observableArrayList(rows));
            revenueLabel.setText(String.format(Locale.ROOT,"%.2f",SalesService.salesTotal(from,to)));
            countLabel.setText(String.valueOf(SalesService.salesCount(from,to)));
            try(Connection c=Database.getConnection()){
                purchasesLabel.setText(money(c,"SELECT COALESCE(SUM(quantity*unit_cost),0) FROM purchases WHERE date(purchased_at) BETWEEN date(?) AND date(?)",from,to));
                dispensingLabel.setText(money(c,"SELECT COALESCE(SUM(total),0) FROM dispensing WHERE date(dispensed_at) BETWEEN date(?) AND date(?)",from,to));
                dispenseCountLabel.setText(count(c,"SELECT COUNT(*) FROM dispensing WHERE date(dispensed_at) BETWEEN date(?) AND date(?)",from,to));
                stockValueLabel.setText(money(c,"SELECT COALESCE(SUM(stock*cost_price),0) FROM medicines WHERE cost_price>0",null,null));
                unknownStockUnitsLabel.setText(count(c,"SELECT COALESCE(SUM(stock),0) FROM medicines WHERE stock>0 AND cost_price<=0",null,null));
            }
            SalesService.ProfitSummary profit=SalesService.profitSummary(from,to);
            salesCostLabel.setText(String.format(Locale.ROOT,"%.2f",profit.salesCostOfGoods()));salesProfitLabel.setText(String.format(Locale.ROOT,"%.2f",profit.salesGrossProfit()));
            dispensingCostLabel.setText(String.format(Locale.ROOT,"%.2f",profit.dispensingCostOfGoods()));dispensingProfitLabel.setText(String.format(Locale.ROOT,"%.2f",profit.dispensingGrossProfit()));
            grossProfitLabel.setText(String.format(Locale.ROOT,"%.2f",profit.knownGrossProfit()));uncostedTransactionsLabel.setText(String.valueOf(profit.uncostedTransactions()));
            uncostedRevenueLabel.setText(String.format(Locale.ROOT,"%.2f",profit.uncostedRevenue()));
            statusLabel.setText(rows.size()+" POS sale(s). Gross profit includes fully costed POS sales and dispensing only. Uncosted transactions are excluded; purchases are not deducted again because COGS is recognized when stock is sold or dispensed.");
        }catch(Exception e){AppLogger.error("Refresh sales and pharmacy reports",e);statusLabel.setText("The report operation failed. Please refresh and try again.");}
    }

    private String count(Connection c,String sql,LocalDate from,LocalDate to)throws SQLException{
        try(PreparedStatement p=c.prepareStatement(sql)){if(from!=null){p.setString(1,from.toString());p.setString(2,to.toString());}try(ResultSet r=p.executeQuery()){return r.next()?String.valueOf(r.getLong(1)):"0";}}
    }
    private String money(Connection c,String sql,LocalDate from,LocalDate to)throws SQLException{
        try(PreparedStatement p=c.prepareStatement(sql)){
            if(from!=null){p.setString(1,from.toString());p.setString(2,to.toString());}
            try(ResultSet r=p.executeQuery()){return r.next()?String.format(Locale.ROOT,"%.2f",r.getDouble(1)):"0.00";}
        }
    }
}
