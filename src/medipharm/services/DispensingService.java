package medipharm.services;

import medipharm.config.Database;
import medipharm.models.DispensingHistoryEntry;
import medipharm.models.Patient;
import medipharm.database.PatientDAO;
import medipharm.util.Money;
import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class DispensingService {
    private DispensingService() {}


    /** Result of one atomic FEFO dispense, which may span several stock batches. */
    public record FefoDispenseResult(List<Long> transactionIds, List<String> allocations, long totalCents) {
        public FefoDispenseResult {
            transactionIds = List.copyOf(transactionIds);
            allocations = List.copyOf(allocations);
        }
        public long primaryTransactionId() { return transactionIds.isEmpty() ? 0L : transactionIds.get(0); }
    }

    private record EligibleBatch(int id, String batch, int stock, long priceCents, Long costCents) {}

    /** Typed dispensing boundary for UI callers. */
    public static ServiceResult<FefoDispenseResult> dispenseFEFOFromFormResult(
            int selectedProductId, Long patientId, String quantityText, String user,
            String diagnosis, String prescriptionRef) {
        return ServiceResult.capture(() ->
                dispenseFEFOFromForm(selectedProductId, patientId, quantityText, user, diagnosis, prescriptionRef));
    }

    /** Typed atomic new-patient registration plus dispensing boundary. */
    public static ServiceResult<FefoDispenseResult> registerAndDispenseFEFOResult(
            Patient patient, int selectedProductId, int quantity, String user,
            String diagnosis, String prescriptionRef) {
        return ServiceResult.capture(() ->
                registerAndDispenseFEFO(patient, selectedProductId, quantity, user, diagnosis, prescriptionRef));
    }

    public static FefoDispenseResult dispenseFEFOFromForm(int selectedProductId, Long patientId,
                                                           String quantityText, String user,
                                                           String diagnosis, String prescriptionRef)
            throws SQLException {
        int quantity;
        try {
            quantity = Integer.parseInt(quantityText == null ? "" : quantityText.trim());
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Quantity must be a whole number greater than zero.");
        }
        if (quantity <= 0) throw new IllegalArgumentException("Quantity must be greater than zero.");
        return dispenseFEFO(selectedProductId, patientId, quantity, user, diagnosis, prescriptionRef);
    }

    /**
     * Dispenses from the earliest-expiring eligible batches first. If more than
     * one batch is needed, one dispensing row is written per batch, but all stock
     * deductions, dispensing rows and audit entries commit or roll back together.
     */
    public static FefoDispenseResult dispenseFEFO(int selectedProductId, Long patientId, int quantity,
                                                   String user, String diagnosis, String prescriptionRef)
            throws SQLException {
        if (quantity <= 0) throw new IllegalArgumentException("Quantity must be greater than zero.");
        if (user == null || user.isBlank()) throw new IllegalArgumentException("An authenticated user is required.");

        return TransactionManager.execute(c -> dispenseFEFOInTransaction(c, selectedProductId, patientId,
                quantity, user, diagnosis, prescriptionRef));
    }


    /** Creates a patient and completes their FEFO dispense in one database transaction. */
    public static FefoDispenseResult registerAndDispenseFEFO(Patient patient, int selectedProductId,
                                                               int quantity, String user,
                                                               String diagnosis, String prescriptionRef)
            throws SQLException {
        if (patient == null) throw new IllegalArgumentException("New patient details are required.");
        if (patient.getFullName() == null || patient.getFullName().isBlank())
            throw new IllegalArgumentException("Patient name is required.");
        if (patient.getAge() != null && (patient.getAge() < 0 || patient.getAge() > 130))
            throw new IllegalArgumentException("Enter a valid age between 0 and 130.");
        if (quantity <= 0) throw new IllegalArgumentException("Quantity must be greater than zero.");
        if (user == null || user.isBlank()) throw new IllegalArgumentException("An authenticated user is required.");

        return TransactionManager.execute(c -> {
            long patientId = PatientDAO.addReturningId(c, patient);
            try (PreparedStatement p = c.prepareStatement(
                    "INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")) {
                p.setString(1, user);
                p.setString(2, "PATIENT_REGISTERED_FOR_DISPENSING");
                p.setString(3, "patient_id=" + patientId + "; name=" + patient.getFullName().trim());
                p.executeUpdate();
            }
            return dispenseFEFOInTransaction(c, selectedProductId, patientId, quantity,
                    user, diagnosis, prescriptionRef);
        });
    }

    private static FefoDispenseResult dispenseFEFOInTransaction(Connection c, int selectedProductId,
                                                                  Long patientId, int quantity, String user,
                                                                  String diagnosis, String prescriptionRef)
            throws SQLException {
            String name;
            String strength;
            String dosageForm;
            try (PreparedStatement p = c.prepareStatement(
                    "SELECT name,strength,dosage_form FROM medicines WHERE id=? AND deleted_at IS NULL")) {
                p.setInt(1, selectedProductId);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next()) throw new SQLException("The selected medicine is no longer available. Refresh and retry.");
                    name = r.getString("name");
                    strength = r.getString("strength");
                    dosageForm = r.getString("dosage_form");
                }
            }

            List<EligibleBatch> batches = new ArrayList<>();
            long available = 0L;
            String sql = "SELECT id,batch,stock,price_cents,cost_price_cents FROM medicines "
                    + "WHERE deleted_at IS NULL AND name=? COLLATE NOCASE "
                    + "AND COALESCE(strength,'')=? COLLATE NOCASE "
                    + "AND COALESCE(dosage_form,'')=? COLLATE NOCASE "
                    + "AND stock>0 AND expiry IS NOT NULL AND date(expiry)>=date('now') "
                    + "ORDER BY date(expiry) ASC,batch COLLATE NOCASE,id";
            try (PreparedStatement p = c.prepareStatement(sql)) {
                p.setString(1, name);
                p.setString(2, strength == null ? "" : strength.trim());
                p.setString(3, dosageForm == null ? "" : dosageForm.trim());
                try (ResultSet r = p.executeQuery()) {
                    while (r.next()) {
                        long cost = r.getLong("cost_price_cents");
                        Long costCents = r.wasNull() || cost <= 0 ? null : cost;
                        EligibleBatch batch = new EligibleBatch(r.getInt("id"), r.getString("batch"),
                                r.getInt("stock"), r.getLong("price_cents"), costCents);
                        batches.add(batch);
                        available = Math.addExact(available, batch.stock());
                    }
                }
            }

            if (available < quantity) {
                throw new IllegalArgumentException("Insufficient unexpired stock. Available: " + available
                        + " unit(s); requested: " + quantity + ". Expired and undated batches are excluded.");
            }

            List<Long> transactionIds = new ArrayList<>();
            List<String> allocations = new ArrayList<>();
            long totalCents = 0L;
            int remaining = quantity;
            for (EligibleBatch batch : batches) {
                if (remaining == 0) break;
                int allocated = Math.min(remaining, batch.stock());

                try (PreparedStatement p = c.prepareStatement(
                        "UPDATE medicines SET stock=stock-? WHERE id=? AND stock>=? "
                                + "AND deleted_at IS NULL AND date(expiry)>=date('now')")) {
                    p.setInt(1, allocated);
                    p.setInt(2, batch.id());
                    p.setInt(3, allocated);
                    if (p.executeUpdate() != 1)
                        throw new SQLException("Stock changed during FEFO dispensing. Refresh and retry.");
                }

                long transactionTotal = Math.multiplyExact(batch.priceCents(), (long) allocated);
                long transactionId = insertDispensingRecord(c, batch.id(), patientId, allocated, user,
                        diagnosis, prescriptionRef, batch.priceCents(), batch.costCents());
                transactionIds.add(transactionId);
                totalCents = Math.addExact(totalCents, transactionTotal);
                allocations.add("Batch " + (batch.batch() == null || batch.batch().isBlank()
                        ? "—" : batch.batch()) + ": " + allocated + " unit(s)");

                try (PreparedStatement p = c.prepareStatement(
                        "INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")) {
                    p.setString(1, user);
                    p.setString(2, "DISPENSE_FEFO");
                    p.setString(3, "dispensing_id=" + transactionId + "; medicine_id=" + batch.id()
                            + "; batch=" + Objects.toString(batch.batch(), "")
                            + "; quantity=" + allocated + "; allocation=" + (allocations.size()));
                    p.executeUpdate();
                }
                remaining -= allocated;
            }

            return new FefoDispenseResult(transactionIds, allocations, totalCents);
    }

    private static long insertDispensingRecord(Connection c, int medicineId, Long patientId, int quantity,
                                                String user, String diagnosis, String prescriptionRef,
                                                long priceCents, Long unitCostCents) throws SQLException {
        long totalCents = Math.multiplyExact(priceCents, (long) quantity);
        try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO dispensing(medicine_id,patient_id,quantity,dispensed_by,diagnosis,prescription_ref,unit_price_cents,total_cents,unit_cost_cents) "
                        + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            p.setInt(1, medicineId);
            if (patientId == null) p.setNull(2, Types.INTEGER); else p.setLong(2, patientId);
            p.setInt(3, quantity);
            p.setString(4, user);
            p.setString(5, diagnosis);
            p.setString(6, prescriptionRef);
            p.setLong(7, priceCents);
            p.setLong(8, totalCents);
            if (unitCostCents == null) p.setNull(9, Types.INTEGER);
            else p.setLong(9, unitCostCents);
            p.executeUpdate();
            try (ResultSet keys = p.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Dispensing record was not created.");
                return keys.getLong(1);
            }
        }
    }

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
                    "INSERT INTO dispensing(medicine_id,patient_id,quantity,dispensed_by,diagnosis,prescription_ref,unit_price_cents,total_cents,unit_cost_cents) "
                            + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setInt(1, medicineId);
                if (patientId == null) p.setNull(2, Types.INTEGER); else p.setLong(2, patientId);
                p.setInt(3, quantity);
                p.setString(4, user);
                p.setString(5, diagnosis);
                p.setString(6, prescriptionRef);
                p.setLong(7, priceCents);
                p.setLong(8, totalCents);
                if (unitCostCents == null) p.setNull(9, Types.INTEGER);
                else p.setLong(9, unitCostCents);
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
                + "p.age,p.sex,m.name,m.strength,m.batch,d.quantity,d.total_cents,d.dispensed_by,"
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
