package medipharm.services;

import medipharm.config.Database;
import medipharm.models.User;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Admin review queue for historical transactions with missing captured unit cost.
 * Suggested costs are hints from purchase history, never silently applied.
 */
public final class UncostedTransactionService {
    public enum Source { POS_SALE, DISPENSING }

    public record Candidate(Source source, long lineId, long transactionId, String reference,
                             int medicineId, String medicineName, String batch, int quantity,
                             String occurredAt, long revenueCents, Long suggestedUnitCostCents) { }

    private UncostedTransactionService() { }

    public static List<Candidate> findCandidates() throws SQLException {
        String sql = """
                SELECT 'POS_SALE' AS source, si.id AS line_id, s.id AS transaction_id,
                       s.receipt_no AS reference, si.medicine_id, si.medicine_name,
                       si.batch, si.quantity, s.created_at AS occurred_at, si.line_total_cents AS revenue_cents,
                       (SELECT p.unit_cost_cents FROM purchases p
                        WHERE p.medicine_id=si.medicine_id AND p.unit_cost_cents>0
                          AND datetime(p.purchased_at)<=datetime(s.created_at)
                        ORDER BY datetime(p.purchased_at) DESC,p.id DESC LIMIT 1) AS suggested_cost
                FROM sale_items si JOIN sales s ON s.id=si.sale_id
                WHERE s.status='COMPLETED' AND (si.unit_cost_cents IS NULL OR si.unit_cost_cents<=0)
                UNION ALL
                SELECT 'DISPENSING' AS source, d.id AS line_id, d.id AS transaction_id,
                       'DISP-' || d.id AS reference, d.medicine_id, m.name AS medicine_name,
                       NULL AS batch, d.quantity, d.dispensed_at AS occurred_at, d.total_cents AS revenue_cents,
                       (SELECT p.unit_cost_cents FROM purchases p
                        WHERE p.medicine_id=d.medicine_id AND p.unit_cost_cents>0
                          AND datetime(p.purchased_at)<=datetime(d.dispensed_at)
                        ORDER BY datetime(p.purchased_at) DESC,p.id DESC LIMIT 1) AS suggested_cost
                FROM dispensing d JOIN medicines m ON m.id=d.medicine_id
                WHERE d.unit_cost_cents IS NULL OR d.unit_cost_cents<=0
                ORDER BY occurred_at DESC, line_id DESC
                """;
        List<Candidate> candidates = new ArrayList<>();
        try (Connection connection = Database.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                long suggested = result.getLong("suggested_cost");
                Long suggestedCost = result.wasNull() ? null : suggested;
                candidates.add(new Candidate(Source.valueOf(result.getString("source")),
                        result.getLong("line_id"), result.getLong("transaction_id"),
                        result.getString("reference"), result.getInt("medicine_id"),
                        result.getString("medicine_name"), result.getString("batch"),
                        result.getInt("quantity"), result.getString("occurred_at"),
                        result.getLong("revenue_cents"), suggestedCost));
            }
        }
        return List.copyOf(candidates);
    }

    /**
     * Applies an explicitly reviewed cost to one historical line. Requires an active
     * administrator and records the correction in the audit log in the same transaction.
     */
    public static void applyReviewedCost(Source source, long lineId, long unitCostCents,
                                         User administrator) throws SQLException {
        if (source == null || lineId <= 0 || unitCostCents <= 0)
            throw new IllegalArgumentException("Choose a transaction and enter a positive unit cost.");
        if (administrator == null || !administrator.active || administrator.role == null
                || !administrator.role.equalsIgnoreCase("ADMIN"))
            throw new IllegalArgumentException("An active administrator is required to correct historical costs.");

        TransactionManager.execute(connection -> {
            String table = source == Source.POS_SALE ? "sale_items" : "dispensing";
            String sql = "UPDATE " + table + " SET unit_cost_cents=? WHERE id=? "
                    + "AND (unit_cost_cents IS NULL OR unit_cost_cents<=0)";
            int updated;
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setLong(1, unitCostCents);
                statement.setLong(2, lineId);
                updated = statement.executeUpdate();
            }
            if (updated != 1) {
                throw new IllegalStateException("This line was already corrected or no longer exists. Refresh the review queue.");
            }
            String details = "Historical unit cost corrected; source=" + source
                    + "; line_id=" + lineId + "; unit_cost_cents=" + unitCostCents;
            try (PreparedStatement audit = connection.prepareStatement(
                    "INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")) {
                audit.setString(1, administrator.username);
                audit.setString(2, "HISTORICAL_COST_CORRECTED");
                audit.setString(3, details);
                audit.executeUpdate();
            }
            return null;
        });
    }
}
