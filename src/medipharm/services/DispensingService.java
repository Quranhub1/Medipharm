package medipharm.services;

import medipharm.config.Database;
import java.sql.*;

public final class DispensingService {
    private DispensingService() {}

    /**
     * Dispense medicine within its own connection/transaction.
     * Backward-compatible entry point used by controllers.
     */
    public static long dispense(int medicineId, Integer patientId, int quantity, String user,
                                String diagnosis, String prescriptionRef) throws SQLException {
        try (Connection c = Database.getConnection()) {
            c.setAutoCommit(false);
            try {
                long id = dispense(c, medicineId, patientId, quantity, user, diagnosis, prescriptionRef);
                c.commit();
                return id;
            } catch (Exception e) {
                c.rollback();
                if (e instanceof SQLException) throw (SQLException) e;
                if (e instanceof RuntimeException) throw (RuntimeException) e;
                throw new SQLException(e);
            }
        }
    }

    /**
     * Dispense medicine within an existing transaction.
     * The caller controls {@link Connection#setAutoCommit(boolean)}, commit, and rollback,
     * allowing multiple DAO calls to share one transaction.
     */
    public static long dispense(Connection c, int medicineId, Integer patientId, int quantity, String user,
                                String diagnosis, String prescriptionRef) throws SQLException {
        if (quantity <= 0) throw new IllegalArgumentException("Quantity must be greater than zero");

        long unitPriceCents;
        try (PreparedStatement p = c.prepareStatement("SELECT price,stock FROM medicines WHERE id=?")) {
            p.setInt(1, medicineId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) throw new SQLException("Medicine not found");
                if (r.getInt("stock") < quantity) throw new SQLException("Insufficient stock");
                unitPriceCents = r.getLong("price"); // price stored in cents
            }
        }

        try (PreparedStatement p = c.prepareStatement("UPDATE medicines SET stock=stock-? WHERE id=? AND stock>=?")) {
            p.setInt(1, quantity);
            p.setInt(2, medicineId);
            p.setInt(3, quantity);
            if (p.executeUpdate() != 1) throw new SQLException("Stock changed during dispensing; refresh and retry");
        }

        long id;
        try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO dispensing(medicine_id,patient_id,quantity,unit_price,total,dispensed_by,diagnosis,prescription_ref) VALUES(?,?,?,?,?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            p.setInt(1, medicineId);
            if (patientId == null) p.setNull(2, Types.INTEGER);
            else p.setInt(2, patientId);
            p.setInt(3, quantity);
            p.setLong(4, unitPriceCents);
            p.setLong(5, unitPriceCents * quantity);
            p.setString(6, user);
            p.setString(7, diagnosis);
            p.setString(8, prescriptionRef);
            p.executeUpdate();
            try (ResultSet keys = p.getGeneratedKeys()) {
                id = keys.next() ? keys.getLong(1) : -1;
            }
        }

        try (PreparedStatement p = c.prepareStatement("INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")) {
            p.setString(1, user);
            p.setString(2, "DISPENSE");
            p.setString(3, "dispensing_id=" + id + "; medicine_id=" + medicineId + "; quantity=" + quantity);
            p.executeUpdate();
        }
        return id;
    }
}
