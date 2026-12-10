package medipharm.services;

import medipharm.config.Database;
import medipharm.models.Supplier;
import medipharm.util.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.util.*;

public final class PurchasingService {
    private PurchasingService() {}

    public static List<Supplier> suppliers() throws SQLException {
        List<Supplier> out = new ArrayList<>();
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement("SELECT id,name,phone FROM suppliers ORDER BY name");
             ResultSet r = p.executeQuery()) {
            while (r.next()) out.add(new Supplier(r.getInt(1), r.getString(2), r.getString(3)));
        }
        return out;
    }

    public static void addSupplier(String name,String contact,String phone,String email,String address) throws SQLException {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Supplier name is required.");
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(
                     "INSERT INTO suppliers(name,contact_person,phone,email,address) VALUES(?,?,?,?,?)")) {
            p.setString(1,name.trim());p.setString(2,blank(contact));p.setString(3,blank(phone));
            p.setString(4,blank(email));p.setString(5,blank(address));p.executeUpdate();
        }
    }

    /** Typed stock-receipt boundary for UI callers. */
    public static ServiceResult<Long> receiveFromFormResult(int supplierId,String invoice,int medicineId,
                                                              String quantityText,String unitCostText,String username) {
        return ServiceResult.capture(() ->
                receiveFromForm(supplierId, invoice, medicineId, quantityText, unitCostText, username));
    }

    public static long receiveFromForm(int supplierId,String invoice,int medicineId,String quantityText,
                                       String unitCostText,String username) throws SQLException {
        int quantity;
        try{quantity=Integer.parseInt(quantityText==null?"":quantityText.trim());}
        catch(NumberFormatException error){throw new IllegalArgumentException("Quantity must be a whole number greater than zero.");}
        long unitCostCents=Money.toMinorUnits(unitCostText);
        if(quantity<=0)throw new IllegalArgumentException("Quantity must be greater than zero.");
        if(unitCostCents<=0)throw new IllegalArgumentException("Unit cost must be greater than zero.");
        return receive(supplierId,invoice,medicineId,quantity,Money.fromMinorUnits(unitCostCents),username);
    }

    public static long receive(int supplierId,String invoice,int medicineId,int quantity,double unitCost,String username) throws SQLException {
        if (supplierId <= 0 || medicineId <= 0) throw new IllegalArgumentException("Select a supplier and medicine.");
        if (quantity <= 0) throw new IllegalArgumentException("Quantity must be greater than zero.");
        long unitCostCents = Money.toMinorUnits(unitCost);
        if (unitCostCents <= 0) throw new IllegalArgumentException("Unit cost must be greater than zero.");
        if (username == null || username.isBlank()) throw new IllegalArgumentException("An authenticated user is required.");

        return TransactionManager.execute(c -> {
            int oldStock;
            long oldCostCents;
            try (PreparedStatement p = c.prepareStatement(
                    "SELECT stock,cost_price_cents FROM medicines WHERE id=? AND deleted_at IS NULL")) {
                p.setInt(1,medicineId);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next()) throw new SQLException("Medicine not found or archived.");
                    oldStock = r.getInt("stock");
                    oldCostCents = r.getLong("cost_price_cents");
                }
            }

            long newStock = Math.addExact((long) oldStock, quantity);
            long averageCostCents = oldStock == 0 ? unitCostCents : oldCostCents;
            if (oldStock > 0 && oldCostCents > 0) {
                BigDecimal weighted = BigDecimal.valueOf(oldStock).multiply(BigDecimal.valueOf(oldCostCents))
                        .add(BigDecimal.valueOf(quantity).multiply(BigDecimal.valueOf(unitCostCents)));
                averageCostCents = weighted.divide(BigDecimal.valueOf(newStock), 0, RoundingMode.HALF_UP).longValueExact();
            }

            try (PreparedStatement p = c.prepareStatement(
                    "UPDATE medicines SET stock=stock+?,cost_price_cents=? WHERE id=? AND deleted_at IS NULL")) {
                p.setInt(1,quantity);
                p.setLong(2,averageCostCents);
                p.setInt(3,medicineId);
                if (p.executeUpdate() != 1) throw new SQLException("Medicine not found or archived.");
            }

            long id;
            try (PreparedStatement p = c.prepareStatement(
                    "INSERT INTO purchases(supplier_id,invoice_number,medicine_id,quantity,received_by,unit_cost_cents) "
                            + "VALUES(?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setInt(1,supplierId);p.setString(2,blank(invoice));p.setInt(3,medicineId);p.setInt(4,quantity);
                p.setString(5,username);p.setLong(6,unitCostCents);
                p.executeUpdate();
                try (ResultSet r = p.getGeneratedKeys()) {
                    if (!r.next()) throw new SQLException("Purchase was not recorded.");
                    id = r.getLong(1);
                }
            }

            try (PreparedStatement p = c.prepareStatement(
                    "INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")) {
                p.setString(1,username);p.setString(2,"STOCK_RECEIVED");
                p.setString(3,"purchase_id="+id+"; medicine_id="+medicineId+"; quantity="+quantity+"; unit_cost_cents="+unitCostCents);
                p.executeUpdate();
            }
            return id;
        });
    }

    public static List<medipharm.models.PurchaseRecord> recentPurchases(int limit) throws SQLException {
        List<medipharm.models.PurchaseRecord> out = new ArrayList<>();
        String sql = "SELECT datetime(p.purchased_at,'localtime'),COALESCE(p.invoice_number,''),COALESCE(s.name,'Unspecified'),"
                + "m.name,p.quantity,p.unit_cost_cents,COALESCE(p.received_by,'') "
                + "FROM purchases p JOIN medicines m ON m.id=p.medicine_id LEFT JOIN suppliers s ON s.id=p.supplier_id "
                + "ORDER BY p.purchased_at DESC LIMIT ?";
        try (Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement(sql)) {
            p.setInt(1,Math.max(1,Math.min(limit,500)));
            try (ResultSet r=p.executeQuery()) {
                while (r.next()) out.add(new medipharm.models.PurchaseRecord(r.getString(1),r.getString(2),
                        r.getString(3),r.getString(4),r.getInt(5),Money.fromMinorUnits(r.getLong(6)),r.getString(7)));
            }
        }
        return out;
    }

    private static String blank(String value) { return value==null||value.isBlank()?null:value.trim(); }
}
