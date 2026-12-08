package medipharm.services;

import medipharm.database.MedicineDAO;
import medipharm.models.Medicine;
import java.sql.SQLException;
import java.util.List;

/** Application boundary for inventory use cases. Controllers must not call DAOs directly. */
public final class InventoryService {
    private InventoryService() {}

    public static List<Medicine> medicines() throws SQLException { return MedicineDAO.getAllMedicines(); }
    public static List<Medicine> search(String query) throws SQLException { return MedicineDAO.searchMedicine(query); }
    public static List<Medicine> lowStock() throws SQLException { return MedicineDAO.lowStock(); }
    public static int totalUnits() throws SQLException {
        return medicines().stream().mapToInt(Medicine::getStock).sum();
    }
    public static void add(Medicine medicine, int lowStockThreshold) throws SQLException {
        MedicineDAO.add(medicine, lowStockThreshold);
    }
    public static void update(Medicine medicine) throws SQLException { MedicineDAO.update(medicine); }
    public static void archive(int medicineId) throws SQLException { MedicineDAO.delete(medicineId); }
    public static void adjustStock(int medicineId, int delta) throws SQLException {
        MedicineDAO.updateStock(medicineId, delta);
    }
    public static void dispense(int id, int qty, String actingUser) throws SQLException {
        if (actingUser == null || actingUser.isBlank())
            throw new IllegalArgumentException("An authenticated user is required for dispensing.");
        DispensingService.dispense(id, null, qty, actingUser, null, null);
    }
}
