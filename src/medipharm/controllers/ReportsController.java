package medipharm.controllers;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.SimpleObjectProperty;
import medipharm.config.Database;
import medipharm.models.*;
import medipharm.services.SalesService;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;

public class ReportsController implements UserAwareController {
    @FXML private DatePicker fromDate,toDate;
    @FXML private Label revenueLabel,countLabel,purchasesLabel,dispensingLabel,dispenseCountLabel,stockValueLabel,statusLabel;
    @FXML private TableView<SalesService.SaleRecord> salesTable;
    @FXML private TableColumn<SalesService.SaleRecord,String> receiptColumn,cashierColumn,paymentColumn,statusColumn,dateColumn;
    @FXML private TableColumn<SalesService.SaleRecord,Number> totalColumn;
    @FXML private Button refundButton;
    private User user;
    @Override public void setUser(User user){this.user=user;refundButton.setVisible(user!=null&&"ADMIN".equalsIgnoreCase(user.role));refundButton.setManaged(refundButton.isVisible());refresh();}
    @FXML public void initialize(){fromDate.setValue(LocalDate.now().withDayOfMonth(1));toDate.setValue(LocalDate.now());receiptColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().receiptNo()));cashierColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().cashier()));paymentColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().paymentMethod()));statusColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().status()));dateColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().createdAt()));totalColumn.setCellValueFactory(c->new SimpleObjectProperty<>(c.getValue().total()));refresh();}
    @FXML private void handleRefresh(){refresh();}
    private void refresh(){try{LocalDate from=fromDate.getValue()==null?LocalDate.now().withDayOfMonth(1):fromDate.getValue(),to=toDate.getValue()==null?LocalDate.now():toDate.getValue();if(to.isBefore(from))throw new IllegalArgumentException("End date cannot be before start date.");List<SalesService.SaleRecord> rows=SalesService.salesBetween(from,to);salesTable.setItems(FXCollections.observableArrayList(rows));revenueLabel.setText(String.format(Locale.ROOT,"%.2f",SalesService.salesTotal(from,to)));countLabel.setText(String.valueOf(SalesService.salesCount(from,to)));try(Connection c=Database.getConnection()){purchasesLabel.setText(money(c,"SELECT COALESCE(SUM(quantity*unit_cost),0) FROM purchases WHERE date(purchased_at) BETWEEN date(?) AND date(?)",from,to));dispensingLabel.setText(money(c,"SELECT COALESCE(SUM(total),0) FROM dispensing WHERE date(dispensed_at) BETWEEN date(?) AND date(?)",from,to));dispenseCountLabel.setText(money(c,"SELECT COUNT(*) FROM dispensing WHERE date(dispensed_at) BETWEEN date(?) AND date(?)",from,to));stockValueLabel.setText(money(c,"SELECT COALESCE(SUM(stock*cost_price),0) FROM medicines",null,null));}statusLabel.setText(rows.size()+" sales transaction(s); figures cover the selected date range except current stock value.");}catch(Exception e){statusLabel.setText("Report failed: "+e.getMessage());}}
    private String money(Connection c,String sql,LocalDate from,LocalDate to)throws SQLException{try(PreparedStatement p=c.prepareStatement(sql)){if(from!=null){p.setString(1,from.toString());p.setString(2,to.toString());}try(ResultSet r=p.executeQuery()){return r.next()?String.format(Locale.ROOT,"%.2f",r.getDouble(1)):"0.00";}}}
    @FXML private void handleRefund(){try{if(user==null||!"ADMIN".equalsIgnoreCase(user.role))throw new SecurityException("Administrator authorization required.");SalesService.SaleRecord sale=salesTable.getSelectionModel().getSelectedItem();if(sale==null)throw new IllegalArgumentException("Select a sale.");if(!"COMPLETED".equalsIgnoreCase(sale.status()))throw new IllegalArgumentException("Only completed sales can be refunded.");TextInputDialog prompt=new TextInputDialog();prompt.setTitle("Authorize refund");prompt.setHeaderText("Refund "+sale.receiptNo());prompt.setContentText("Reason:");Optional<String> reason=prompt.showAndWait();if(reason.isEmpty())return;SalesService.refund(sale.id(),reason.get(),user);refresh();statusLabel.setText("Refund processed and stock restored.");}catch(Exception e){statusLabel.setText("Refund failed: "+e.getMessage());}}
}
