package medipharm.services;

import medipharm.config.Database;
import medipharm.models.DispensingHistoryEntry;
import medipharm.util.Money;
import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public final class DispensingService {
    private DispensingService() {}

    public static long dispenseFromForm(int medicineId,Long patientId,String quantityText,String user,
                                         String diagnosis,String prescriptionRef)throws SQLException {
        int quantity;
        try{quantity=Integer.parseInt(quantityText==null?"":quantityText.trim());}
        catch(NumberFormatException error){throw new IllegalArgumentException("Quantity must be a whole number greater than zero.");}
        if(quantity<=0)throw new IllegalArgumentException("Quantity must be greater than zero.");
        return dispense(medicineId,patientId,quantity,user,diagnosis,prescriptionRef);
    }

    public static long dispense(int medicineId, Long patientId, int quantity, String user,
                                String diagnosis, String prescriptionRef) throws SQLException {
        if (quantity <= 0) throw new IllegalArgumentException("Quantity must be greater than zero.");
        if (user == null || user.isBlank()) throw new IllegalArgumentException("An authenticated user is required.");

        return TransactionManager.execute(c -> {
            long priceCents;
            Long unitCostCents;
            String expiry;
            String medicineName;
            String batch;
            try (PreparedStatement p = c.prepareStatement(
                    "SELECT price_cents,cost_price_cents,stock,expiry,name,batch FROM medicines WHERE id=? AND deleted_at IS NULL")) {
                p.setInt(1, medicineId);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next()) throw new SQLException("Medicine not found or archived.");
                    if (r.getInt("stock") < quantity) throw new SQLException("Insufficient stock.");
                    expiry = r.getString("expiry");
                    medicineName = r.getString("name");
                    batch = r.getString("batch");
                    if (expiry != null && !expiry.isBlank()
                            && LocalDate.parse(expiry.length() >= 10 ? expiry.substring(0, 10) : expiry).isBefore(LocalDate.now()))
                        throw new SQLException("Expired stock cannot be dispensed: " + medicineName + " (batch " + batch + ")");
                    priceCents = r.getLong("price_cents");
                    long recordedCost = r.getLong("cost_price_cents");
                    unitCostCents = recordedCost > 0 ? recordedCost : null;
                }
            }

            try (PreparedStatement p = c.prepareStatement(
                    "UPDATE medicines SET stock=stock-? WHERE id=? AND stock>=? AND deleted_at IS NULL")) {
                p.setInt(1, quantity);
                p.setInt(2, medicineId);
                p.setInt(3, quantity);
                if (p.executeUpdate() != 1) throw new SQLException("Stock changed during dispensing; refresh and retry.");
            }

            long totalCents = Math.multiplyExact(priceCents, (long) quantity);
            long id;
            try (PreparedStatement p = c.prepareStatement(
                    "INSERT INTO dispensing(medicine_id,patient_id,quantity,unit_price,total,dispensed_by,diagnosis,prescription_ref,unit_cost,unit_price_cents,total_cents,unit_cost_cents) "
                            + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setInt(1, medicineId);
                if (patientId == null) p.setNull(2, Types.INTEGER); else p.setLong(2, patientId);
                p.setInt(3, quantity);
                p.setDouble(4, Money.fromMinorUnits(priceCents));
                p.setDouble(5, Money.fromMinorUnits(totalCents));
                p.setString(6, user);
                p.setString(7, diagnosis);
                p.setString(8, prescriptionRef);
                if (unitCostCents == null) { p.setNull(9, Types.REAL); p.setNull(12, Types.INTEGER); }
                else { p.setDouble(9, Money.fromMinorUnits(unitCostCents)); p.setLong(12, unitCostCents); }
                p.setLong(10, priceCents);
                p.setLong(11, totalCents);
                p.executeUpdate();
                try (ResultSet keys = p.getGeneratedKeys()) {
                    if (!keys.next()) throw new SQLException("Dispensing record was not created.");
                    id = keys.getLong(1);
                }
            }

            try (PreparedStatement p = c.prepareStatement(
                    "INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")) {
                p.setString(1, user);
                p.setString(2, "DISPENSE");
                p.setString(3, "dispensing_id=" + id + "; medicine_id=" + medicineId + "; quantity=" + quantity);
                p.executeUpdate();
            }
            return id;
        });
    }

    /** Returns the newest dispensing transactions for the dispensing screen. */
    public static List<DispensingHistoryEntry> recentHistory(int limit) throws SQLException {
        if (limit < 1 || limit > 1000) throw new IllegalArgumentException("History limit must be between 1 and 1000.");
        String sql = "SELECT d.id,d.dispensed_at,p.patient_number,p.full_name,p.phone,"
                + "p.age,p.sex,m.name,m.strength,m.batch,d.quantity,d.total_cents,d.total,d.dispensed_by,"
                + "d.prescription_ref,d.diagnosis "
                + "FROM dispensing d "
                + "LEFT JOIN patients p ON p.id=d.patient_id "
                + "LEFT JOIN medicines m ON m.id=d.medicine_id "
                + "ORDER BY d.dispensed_at DESC,d.id DESC LIMIT ?";
        List<DispensingHistoryEntry> rows = new ArrayList<>();
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, limit);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    String name = r.getString("name");
                    String strength = r.getString("strength");
                    String medicine = name == null ? "Medicine record unavailable"
                            : name + (strength == null || strength.isBlank() ? "" : " " + strength);
                    long cents = r.getLong("total_cents");
                    if (r.wasNull() || (cents == 0 && r.getDouble("total") > 0))
                        cents = Money.toMinorUnits(r.getDouble("total"));
                    rows.add(new DispensingHistoryEntry(
                            r.getLong("id"), r.getString("dispensed_at"),
                            r.getString("patient_number"), r.getString("full_name"), r.getString("phone"),
                            r.getObject("age") == null ? null : r.getString("age"), r.getString("sex"),
                            medicine, r.getString("batch"), r.getInt("quantity"), Money.format(cents),
                            r.getString("dispensed_by"), r.getString("prescription_ref"), r.getString("diagnosis")));
                }
            }
        }
        return rows;
    }
}
