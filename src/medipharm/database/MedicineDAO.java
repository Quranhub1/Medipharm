package medipharm.database;

import medipharm.config.Database;
import medipharm.models.Medicine;
import java.sql.*;
import java.util.*;

public final class MedicineDAO {
    private MedicineDAO() {}

    private static final String SELECT = "SELECT id,name,strength,price,stock,voucher,batch,expiry,entry_date FROM medicines";

    public static List<Medicine> getAllMedicines() throws SQLException {
        return query(SELECT + " ORDER BY name,batch", null);
    }

    public static List<Medicine> searchMedicine(String term) throws SQLException {
        String q = "%" + (term == null ? "" : term.trim()) + "%";
        return query(SELECT + " WHERE name LIKE ? OR strength LIKE ? OR batch LIKE ? ORDER BY name",
                p -> { p.setString(1, q); p.setString(2, q); p.setString(3, q); });
    }

    public static void add(Medicine m) throws SQLException {
        validate(m);
        try (Connection c = Database.getConnection()) {
            add(c, m);
        }
    }

    /** Insert within an existing transaction (caller controls commit/rollback). */
    public static void add(Connection c, Medicine m) throws SQLException {
        validate(m);
        String sql = "INSERT INTO medicines(name,strength,price,stock,voucher,batch,expiry,entry_date) VALUES(?,?,?,?,?,?,?,COALESCE(?,CURRENT_DATE))";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, m.getName().trim());
            p.setString(2, m.getStrength());
            p.setLong(3, m.getPriceCents());
            p.setInt(4, m.getStock());
            p.setString(5, m.getVoucher());
            p.setString(6, m.getBatch());
            p.setString(7, m.getExpiry());
            p.setString(8, m.getEntryDate());
            p.executeUpdate();
        }
    }

    public static void update(Medicine m) throws SQLException {
        validate(m);
        try (Connection c = Database.getConnection()) {
            update(c, m);
        }
    }

    /** Update within an existing transaction (caller controls commit/rollback). */
    public static void update(Connection c, Medicine m) throws SQLException {
        validate(m);
        String sql = "UPDATE medicines SET name=?,strength=?,price=?,stock=?,voucher=?,batch=?,expiry=? WHERE id=?";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, m.getName().trim());
            p.setString(2, m.getStrength());
            p.setLong(3, m.getPriceCents());
            p.setInt(4, m.getStock());
            p.setString(5, m.getVoucher());
            p.setString(6, m.getBatch());
            p.setString(7, m.getExpiry());
            p.setInt(8, m.getId());
            if (p.executeUpdate() != 1) throw new SQLException("Medicine not found");
        }
    }

    public static void delete(int id) throws SQLException {
        try (Connection c = Database.getConnection()) {
            delete(c, id);
        }
    }

    public static void delete(Connection c, int id) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("DELETE FROM medicines WHERE id=?")) {
            p.setInt(1, id);
            if (p.executeUpdate() != 1) throw new SQLException("Medicine not found");
        }
    }

    public static void updateStock(int id, int delta) throws SQLException {
        try (Connection c = Database.getConnection()) {
            updateStock(c, id, delta);
        }
    }

    /** Atomic stock adjustment within an existing transaction. */
    public static void updateStock(Connection c, int id, int delta) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("UPDATE medicines SET stock=stock+? WHERE id=? AND stock+?>=0")) {
            p.setInt(1, delta);
            p.setInt(2, id);
            p.setInt(3, delta);
            if (p.executeUpdate() != 1) throw new SQLException("Medicine not found or insufficient stock");
        }
    }

    public static List<Medicine> lowStock() throws SQLException {
        return query(SELECT + " WHERE stock<=low_stock_level ORDER BY stock", null);
    }

    public static List<Medicine> expiringWithin(int days) throws SQLException {
        if (days < 0) throw new IllegalArgumentException("Days cannot be negative");
        return query(SELECT + " WHERE expiry IS NOT NULL AND date(expiry)<=date('now', '+'||?||' days') AND date(expiry)>=date('now') ORDER BY expiry",
                p -> p.setInt(1, days));
    }

    private interface Binder {
        void bind(PreparedStatement p) throws SQLException;
    }

    private static List<Medicine> query(String sql, Binder binder) throws SQLException {
        List<Medicine> list = new ArrayList<>();
        try (Connection c = Database.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            if (binder != null) binder.bind(p);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    list.add(new Medicine(
                            r.getInt("id"),
                            r.getString("name"),
                            r.getString("strength"),
                            r.getLong("price"),
                            r.getInt("stock"),
                            r.getString("voucher"),
                            r.getString("batch"),
                            r.getString("expiry"),
                            r.getString("entry_date")));
                }
            }
        }
        return list;
    }

    private static void validate(Medicine m) {
        if (m == null || m.getName() == null || m.getName().isBlank())
            throw new IllegalArgumentException("Medicine name is required");
        if (m.getPriceCents() < 0 || m.getStock() < 0)
            throw new IllegalArgumentException("Price and stock cannot be negative");
    }
}
