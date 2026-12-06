package medipharm.services;
import medipharm.database.MedicineDAO;import medipharm.models.Medicine;import java.sql.SQLException;import java.util.List;
public final class InventoryService {
    private InventoryService(){}
    public static List<Medicine> medicines()throws SQLException{return MedicineDAO.getAllMedicines();}
    public static int totalUnits()throws SQLException{return medicines().stream().mapToInt(Medicine::getStock).sum();}
    public static void dispense(int id,int qty)throws SQLException{DispensingService.dispense(id,null,qty,"SYSTEM",null,null);}
}