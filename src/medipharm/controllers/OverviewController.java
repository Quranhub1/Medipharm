package medipharm.controllers;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import medipharm.config.Database;
import medipharm.models.User;
import medipharm.services.SalesService;
import java.sql.*;
import java.time.LocalDate;
import java.util.Locale;

public class OverviewController implements UserAwareController {
    @FXML private Label salesTodayLabel,transactionsLabel,medicineCountLabel,lowStockLabel,expiryLabel,patientsLabel,unitsLabel;
    private User user;
    @Override public void setUser(User user){this.user=user;refresh();}
    @FXML public void initialize(){refresh();}
    @FXML private void handleRefresh(){refresh();}
    private void refresh(){
        try(Connection c=Database.getConnection()){
            LocalDate today=LocalDate.now();salesTodayLabel.setText(String.format(Locale.ROOT,"%.2f",SalesService.salesTotal(today,today)));transactionsLabel.setText(String.valueOf(SalesService.salesCount(today,today)));
            medicineCountLabel.setText(count(c,"SELECT COUNT(*) FROM medicines"));lowStockLabel.setText(count(c,"SELECT COUNT(*) FROM medicines WHERE stock<=low_stock_level"));expiryLabel.setText(count(c,"SELECT COUNT(*) FROM medicines WHERE expiry IS NOT NULL AND date(expiry)<=date('now','+30 days')"));patientsLabel.setText(count(c,"SELECT COUNT(*) FROM patients"));unitsLabel.setText(count(c,"SELECT COALESCE(SUM(stock),0) FROM medicines"));
        }catch(Exception e){if(salesTodayLabel!=null)salesTodayLabel.setText("Unavailable");}
    }
    private String count(Connection c,String sql)throws SQLException{try(Statement s=c.createStatement();ResultSet r=s.executeQuery(sql)){return r.next()?r.getString(1):"0";}}
}
