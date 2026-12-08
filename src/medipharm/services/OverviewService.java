package medipharm.services;

import medipharm.config.Database;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Read model for the dashboard overview. All SQL stays outside JavaFX controllers. */
public final class OverviewService {
    private OverviewService() {}

    public record CategoryStock(String category, long units) {}
    public record Snapshot(String salesToday, String transactionsToday, String medicineCount,
                           String lowStockCount, String expiryCount, String patientCount,
                           String stockUnits, String grossProfitToday, String uncostedToday,
                           List<String> recentSales, List<String> topMedicines,
                           List<String> expiryAlerts, Map<LocalDate, Double> salesTrend,
                           List<CategoryStock> categories) {}

    public static Snapshot load() throws SQLException {
        LocalDate today = LocalDate.now();
        String salesToday = String.format(Locale.ROOT, "%.2f", SalesService.salesTotal(today, today));
        String transactions = Long.toString(SalesService.salesCount(today, today));
        SalesService.ProfitSummary profit = SalesService.profitSummary(today, today);

        try (Connection c = Database.getConnection()) {
            String medicines = count(c, "SELECT COUNT(*) FROM medicines WHERE deleted_at IS NULL");
            String lowStock = count(c, "SELECT COUNT(*) FROM medicines WHERE deleted_at IS NULL AND stock<=low_stock_level");
            String expiry = count(c, "SELECT COUNT(*) FROM medicines WHERE deleted_at IS NULL AND expiry IS NOT NULL AND date(expiry)<=date(?)", today.plusDays(30).toString());
            String patients = count(c, "SELECT COUNT(*) FROM patients");
            String units = count(c, "SELECT COALESCE(SUM(stock),0) FROM medicines WHERE deleted_at IS NULL");
            return new Snapshot(salesToday, transactions, medicines, lowStock, expiry, patients, units,
                    String.format(Locale.ROOT, "%.2f", profit.knownGrossProfit()),
                    profit.uncostedTransactions() + " transaction(s)",
                    recentSales(c), topMedicines(c), expiryAlerts(c,today.plusDays(60)), salesTrend(c), categoryStock(c));
        }
    }

    private static String count(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(sql)) {
            return r.next() ? r.getString(1) : "0";
        }
    }

    private static String count(Connection c,String sql,String parameter)throws SQLException{
        try(PreparedStatement p=c.prepareStatement(sql)){
            p.setString(1,parameter);
            try(ResultSet r=p.executeQuery()){return r.next()?r.getString(1):"0";}
        }
    }

    private static List<String> recentSales(Connection c) throws SQLException {
        List<String> rows = new ArrayList<>();
        String sql = "SELECT receipt_no,cashier_username,total_cents,status,datetime(created_at,'localtime') FROM sales ORDER BY id DESC LIMIT 8";
        try (PreparedStatement p = c.prepareStatement(sql); ResultSet r = p.executeQuery()) {
            while (r.next()) rows.add(r.getString(1) + " | " + r.getString(2) + " | "
                    + String.format(Locale.ROOT, "%.2f", medipharm.util.Money.fromMinorUnits(r.getLong(3))) + " | " + r.getString(4) + " | " + r.getString(5));
        }
        return rows;
    }

    private static List<String> topMedicines(Connection c) throws SQLException {
        List<String> rows = new ArrayList<>();
        String sql = "SELECT si.medicine_name,SUM(si.quantity) qty,SUM(si.line_total_cents) amount_cents "
                + "FROM sale_items si JOIN sales s ON s.id=si.sale_id WHERE s.status='COMPLETED' "
                + "GROUP BY si.medicine_id,si.medicine_name ORDER BY qty DESC LIMIT 8";
        try (PreparedStatement p = c.prepareStatement(sql); ResultSet r = p.executeQuery()) {
            while (r.next()) rows.add(r.getString(1) + " — " + r.getLong(2) + " sold | "
                    + String.format(Locale.ROOT, "%.2f", medipharm.util.Money.fromMinorUnits(r.getLong(3))));
        }
        return rows;
    }

    private static List<String> expiryAlerts(Connection c,LocalDate cutoff) throws SQLException {
        List<String> rows = new ArrayList<>();
        String sql = "SELECT name,batch,expiry,stock FROM medicines WHERE deleted_at IS NULL AND expiry IS NOT NULL "
                + "AND date(expiry)<=date(?) ORDER BY date(expiry) LIMIT 12";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1,cutoff.toString());
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) rows.add(r.getString(1) + " | Batch " + Objects.toString(r.getString(2), "-")
                        + " | " + r.getString(3) + " | Qty " + r.getInt(4));
            }
        }
        return rows;
    }

    private static Map<LocalDate, Double> salesTrend(Connection c) throws SQLException {
        Map<LocalDate, Double> totals = new HashMap<>();
        String sql = "SELECT date(created_at,'localtime') day,SUM(total_cents)/100.0 total FROM sales WHERE status='COMPLETED' "
                + "AND date(created_at,'localtime')>=date('now','localtime','-6 days') GROUP BY date(created_at,'localtime')";
        try (PreparedStatement p = c.prepareStatement(sql); ResultSet r = p.executeQuery()) {
            while (r.next()) totals.put(LocalDate.parse(r.getString(1)), r.getDouble(2));
        }
        return totals;
    }

    private static List<CategoryStock> categoryStock(Connection c) throws SQLException {
        List<CategoryStock> rows = new ArrayList<>();
        String sql = "SELECT COALESCE(NULLIF(TRIM(category),''),'Uncategorized') category,SUM(stock) units "
                + "FROM medicines WHERE deleted_at IS NULL GROUP BY COALESCE(NULLIF(TRIM(category),''),'Uncategorized') "
                + "HAVING SUM(stock)>0 ORDER BY units DESC,category COLLATE NOCASE";
        try (PreparedStatement p = c.prepareStatement(sql); ResultSet r = p.executeQuery()) {
            while (r.next()) rows.add(new CategoryStock(r.getString("category"), r.getLong("units")));
        }
        return rows;
    }
}
