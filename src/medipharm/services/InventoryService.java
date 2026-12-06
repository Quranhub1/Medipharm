package medipharm.services;

import medipharm.database.MedicineDAO;
import medipharm.models.Medicine;
import java.sql.SQLException;
import java.util.List;

public final class InventoryService {
    private InventoryService() {}

    public static List<Medicine> medicines() throws SQLException {
        return MedicineDAO.getAllMedicines();
    }

    public static int totalUnits() throws SQLException {
        return medicines().stream().mapToInt(Medicine::getStock).sum();
    }

    /**
     * Record an inventory dispense. Requires the user performing the action so the audit log
     * reflects the real actor instead of a hardcoded "SYSTEM".
     */
    public static void dispense(int id, int qty, String user) throws SQLException {
        DispensingService.dispense(id, null, qty, user, null, null);
    }
}
