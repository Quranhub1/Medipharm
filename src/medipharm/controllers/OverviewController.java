package medipharm.controllers;


import medipharm.util.AppLogger;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.chart.*;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import medipharm.config.Database;
import medipharm.models.User;
import medipharm.services.SalesService;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class OverviewController implements UserAwareController {
    private static final String[] CATEGORY_COLORS = {
        "#3478C8", "#21A179", "#E5A23B", "#9367C6", "#D65A65",
        "#36A6B5", "#8A9A42", "#D17B42", "#64748B", "#B45A9A"
    };

    @FXML private Label salesTodayLabel,transactionsLabel,medicineCountLabel,lowStockLabel,expiryLabel,patientsLabel,unitsLabel;
    @FXML private Label profitTodayLabel,uncostedTodayLabel;
    @FXML private ListView<String> recentSalesList,topMedicinesList,expiryAlertsList;
    @FXML private BarChart<String,Number> salesTrendChart;
    @FXML private PieChart categoryChart;
    @FXML private HBox categoryLegend;
    private User user;

    @Override public void setUser(User user){this.user=user;refresh();}
    @FXML public void initialize(){refresh();}
    @FXML private void handleRefresh(){refresh();}

    private void refresh(){
        try(Connection c=Database.getConnection()){
            LocalDate today=LocalDate.now();
            salesTodayLabel.setText(String.format(Locale.ROOT,"%.2f",SalesService.salesTotal(today,today)));
            transactionsLabel.setText(String.valueOf(SalesService.salesCount(today,today)));
            SalesService.ProfitSummary todayProfit=SalesService.profitSummary(today,today);
            profitTodayLabel.setText(String.format(Locale.ROOT,"%.2f",todayProfit.knownGrossProfit()));
            uncostedTodayLabel.setText(todayProfit.uncostedTransactions()+" transaction(s)");
            medicineCountLabel.setText(count(c,"SELECT COUNT(*) FROM medicines"));
            lowStockLabel.setText(count(c,"SELECT COUNT(*) FROM medicines WHERE stock<=low_stock_level"));
            expiryLabel.setText(count(c,"SELECT COUNT(*) FROM medicines WHERE expiry IS NOT NULL AND date(expiry)<=date('now','+30 days')"));
            patientsLabel.setText(count(c,"SELECT COUNT(*) FROM patients"));
            unitsLabel.setText(count(c,"SELECT COALESCE(SUM(stock),0) FROM medicines"));
            loadRecentSales(c);loadTopMedicines(c);loadExpiryAlerts(c);loadSalesTrend(c);loadCategoryChart(c);
        }catch(Exception e){ AppLogger.error("OverviewController operation", e);if(salesTodayLabel!=null)salesTodayLabel.setText("Unavailable");}
    }

    private String count(Connection c,String sql)throws SQLException{try(Statement s=c.createStatement();ResultSet r=s.executeQuery(sql)){return r.next()?r.getString(1):"0";}}
    private void loadRecentSales(Connection c)throws SQLException{List<String> rows=new ArrayList<>();try(PreparedStatement p=c.prepareStatement("SELECT receipt_no,cashier_username,total,status,created_at FROM sales ORDER BY id DESC LIMIT 8");ResultSet r=p.executeQuery()){while(r.next())rows.add(r.getString(1)+" | "+r.getString(2)+" | "+String.format(Locale.ROOT,"%.2f",r.getDouble(3))+" | "+r.getString(4)+" | "+r.getString(5));}recentSalesList.setItems(FXCollections.observableArrayList(rows));}
    private void loadTopMedicines(Connection c)throws SQLException{List<String> rows=new ArrayList<>();String sql="SELECT si.medicine_name,SUM(si.quantity) qty,SUM(si.line_total) amount FROM sale_items si JOIN sales s ON s.id=si.sale_id WHERE s.status='COMPLETED' GROUP BY si.medicine_id,si.medicine_name ORDER BY qty DESC LIMIT 8";try(PreparedStatement p=c.prepareStatement(sql);ResultSet r=p.executeQuery()){while(r.next())rows.add(r.getString(1)+" — "+r.getInt(2)+" sold | "+String.format(Locale.ROOT,"%.2f",r.getDouble(3)));}topMedicinesList.setItems(FXCollections.observableArrayList(rows));}
    private void loadExpiryAlerts(Connection c)throws SQLException{List<String> rows=new ArrayList<>();String sql="SELECT name,batch,expiry,stock FROM medicines WHERE expiry IS NOT NULL AND date(expiry)<=date('now','+60 days') ORDER BY date(expiry) LIMIT 12";try(PreparedStatement p=c.prepareStatement(sql);ResultSet r=p.executeQuery()){while(r.next())rows.add(r.getString(1)+" | Batch "+Objects.toString(r.getString(2),"-")+" | "+r.getString(3)+" | Qty "+r.getInt(4));}expiryAlertsList.setItems(FXCollections.observableArrayList(rows));}
    private void loadSalesTrend(Connection c)throws SQLException{Map<LocalDate,Double> totals=new HashMap<>();String sql="SELECT date(created_at) day,SUM(total) total FROM sales WHERE status='COMPLETED' AND date(created_at)>=date('now','-6 days') GROUP BY date(created_at)";try(PreparedStatement p=c.prepareStatement(sql);ResultSet r=p.executeQuery()){while(r.next())totals.put(LocalDate.parse(r.getString(1)),r.getDouble(2));}XYChart.Series<String,Number> series=new XYChart.Series<>();series.setName("Sales");for(int i=6;i>=0;i--){LocalDate day=LocalDate.now().minusDays(i);series.getData().add(new XYChart.Data<>(day.format(DateTimeFormatter.ofPattern("EEE")),totals.getOrDefault(day,0.0)));}salesTrendChart.getData().setAll(series);}

    private void loadCategoryChart(Connection c)throws SQLException{
        List<PieChart.Data> data=new ArrayList<>();
        Map<String,String> categoryColors=new HashMap<>();
        String sql="SELECT COALESCE(NULLIF(TRIM(category),''),'Uncategorized') category,SUM(stock) units " +
                   "FROM medicines " +
                   "GROUP BY COALESCE(NULLIF(TRIM(category),''),'Uncategorized') " +
                   "HAVING SUM(stock)>0 " +
                   "ORDER BY units DESC, category COLLATE NOCASE ASC";
        try(PreparedStatement p=c.prepareStatement(sql);ResultSet r=p.executeQuery()){
            while(r.next()){
                String category=r.getString("category");
                int units=r.getInt("units");
                data.add(new PieChart.Data(category+" ("+units+")",units));
                int colorIndex=Math.floorMod(category.toLowerCase(Locale.ROOT).hashCode(),CATEGORY_COLORS.length);
                categoryColors.put(category,CATEGORY_COLORS[colorIndex]);
            }
        }

        // Rebuild both components from the same ordered snapshot on every refresh.
        categoryChart.setAnimated(false);
        categoryChart.setLegendVisible(false);
        categoryChart.setLabelsVisible(false);
        categoryChart.getData().clear();
        categoryLegend.getChildren().clear();
        categoryChart.setData(FXCollections.observableArrayList(data));

        for(PieChart.Data slice:data){
            String category=slice.getName().replaceFirst(" \\(\\d+\\)$","");
            String color=categoryColors.getOrDefault(category,CATEGORY_COLORS[0]);
            if(slice.getNode()!=null)slice.getNode().setStyle("-fx-pie-color: "+color+";");

            Circle marker=new Circle(5,Color.web(color));
            Label label=new Label(slice.getName());
            label.setWrapText(false);
            label.setMinWidth(Label.USE_PREF_SIZE);
            label.setStyle("-fx-font-size:11px; -fx-text-fill:#334155;");
            HBox item=new HBox(6,marker,label);
            item.setAlignment(Pos.CENTER_LEFT);
            item.setMinWidth(HBox.USE_PREF_SIZE);
            item.setPrefWidth(HBox.USE_COMPUTED_SIZE);
            categoryLegend.getChildren().add(item);
        }
        categoryLegend.setMinWidth(HBox.USE_PREF_SIZE);
        categoryLegend.setPrefWidth(HBox.USE_COMPUTED_SIZE);
    }
}
