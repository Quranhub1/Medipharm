package medipharm.services;

import medipharm.database.MedicineDAO;
import medipharm.models.Medicine;
import medipharm.util.Money;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

/** Application boundary for inventory use cases and form validation. */
public final class InventoryService {
    private InventoryService() {}

    public static List<Medicine> medicines() throws SQLException { return MedicineDAO.getAllMedicines(); }
    public static List<Medicine> search(String query) throws SQLException { return MedicineDAO.searchMedicine(query); }
    public static List<Medicine> searchPage(String query,int pageSize,long offset)throws SQLException {
        return MedicineDAO.searchPage(query,pageSize,offset);
    }
    public static long countMatching(String query)throws SQLException { return MedicineDAO.countMatching(query); }
    public static List<Medicine> lowStock() throws SQLException { return MedicineDAO.lowStock(); }
    public static List<Medicine> dispensableMedicines() throws SQLException {
        LocalDate today=LocalDate.now();
        return medicines().stream().filter(m->m.getStock()>0&&isUnexpired(m.getExpiry(),today)).toList();
    }
    private static boolean isUnexpired(String expiry,LocalDate today){
        if(expiry==null||expiry.isBlank())return false;
        try{return !LocalDate.parse(expiry.trim()).isBefore(today);}
        catch(DateTimeParseException invalid){return false;}
    }
    public static int totalUnits() throws SQLException { return medicines().stream().mapToInt(Medicine::getStock).sum(); }

    public static void addFromForm(String name,String strength,String sellingPriceText,String stockText,
                                   String batch,LocalDate expiry,String barcode,String category,
                                   String buyingPriceText,String dosageForm) throws SQLException {
        int threshold=AlertService.getSettings().lowStockUnits();
        addFromForm(name,strength,sellingPriceText,stockText,batch,expiry,barcode,category,buyingPriceText,dosageForm,threshold);
    }

    public static void addFromForm(String name,String strength,String sellingPriceText,String stockText,
                                   String batch,LocalDate expiry,String barcode,String category,
                                   String buyingPriceText,String dosageForm,int lowStockThreshold) throws SQLException {
        if(expiry==null)throw new IllegalArgumentException("Select the expiry date.");
        if(expiry.isBefore(LocalDate.now()))throw new IllegalArgumentException("Expiry date cannot be in the past.");
        long sellingPriceCents=Money.toMinorUnits(sellingPriceText);
        long buyingPriceCents=Money.toMinorUnits(buyingPriceText);
        int stock=parsePositiveInteger(stockText,"Stock amount");
        if(sellingPriceCents<=0)throw new IllegalArgumentException("Selling price must be greater than zero.");
        if(buyingPriceCents<=0)throw new IllegalArgumentException("Buying price must be greater than zero.");
        if(batch==null||batch.isBlank())throw new IllegalArgumentException("Enter the batch number.");
        if(dosageForm==null||dosageForm.isBlank())throw new IllegalArgumentException("Select a dosage form.");
        Medicine medicine=new Medicine(0,name==null||name.isBlank()?"Unspecified medicine":name.trim(),
                blank(strength),Money.fromMinorUnits(sellingPriceCents),stock,"",batch.trim(),expiry.toString(),
                null,blank(barcode),blank(category),Money.fromMinorUnits(buyingPriceCents),dosageForm.trim());
        TransactionManager.run(connection->{MedicineDAO.add(connection,medicine,lowStockThreshold);return null;});
    }

    public static void add(Medicine medicine,int lowStockThreshold)throws SQLException{
        TransactionManager.run(connection->{MedicineDAO.add(connection,medicine,lowStockThreshold);return null;});
    }
    public static void update(Medicine medicine)throws SQLException{
        TransactionManager.run(connection->{MedicineDAO.update(connection,medicine);return null;});
    }
    public static void archive(int medicineId)throws SQLException{
        TransactionManager.run(connection->{MedicineDAO.delete(connection,medicineId);return null;});
    }
    public static void adjustStock(int medicineId,int delta)throws SQLException{
        TransactionManager.run(connection->{MedicineDAO.updateStock(connection,medicineId,delta);return null;});
    }
    public static void dispense(int id,int qty,String actingUser)throws SQLException{
        if(actingUser==null||actingUser.isBlank())throw new IllegalArgumentException("An authenticated user is required for dispensing.");
        DispensingService.dispense(id,null,qty,actingUser,null,null);
    }

    private static int parsePositiveInteger(String value,String field){
        try{int parsed=Integer.parseInt(value==null?"":value.trim());if(parsed<=0)throw new NumberFormatException();return parsed;}
        catch(NumberFormatException error){throw new IllegalArgumentException(field+" must be a whole number greater than zero.");}
    }
    private static String blank(String value){return value==null||value.isBlank()?null:value.trim();}
}
