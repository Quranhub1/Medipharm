package medipharm.services;

import medipharm.database.MedicineDAO;
import medipharm.models.Medicine;
import medipharm.models.DispensableMedicine;
import medipharm.util.Money;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Application boundary for inventory use cases and form validation. */
public final class InventoryService {
    private InventoryService() {}

    public static List<Medicine> medicines() throws SQLException { return MedicineDAO.getAllMedicines(); }

    /** Immutable table projection; controllers need not expose mutable persistence models. */
    public static List<medipharm.models.view.MedicineView> medicineViews() throws SQLException {
        return medicines().stream().map(medicine -> new medipharm.models.view.MedicineView(
                medicine.getId(), medicine.getName(), medicine.getStrength(), medicine.getDosageForm(),
                medicine.getBatch(), medicine.getExpiry(), medicine.getStock(), medicine.getLowStockLevel(),
                medicine.getPriceCents(), medicine.getCostPriceCents(), medicine.getBarcode(), medicine.getCategory())).toList();
    }
    /** Paged immutable inventory projection for JavaFX table consumers. */
    public static List<medipharm.models.view.MedicineView> medicineViews(int page, int pageSize) throws SQLException {
        return medicines(page, pageSize).stream().map(InventoryService::toView).toList();
    }

    /** Search results are projected before reaching the JavaFX table. */
    public static List<medipharm.models.view.MedicineView> searchViews(String query, int page, int pageSize)
            throws SQLException {
        return search(query, page, pageSize).stream().map(InventoryService::toView).toList();
    }

    private static medipharm.models.view.MedicineView toView(Medicine medicine) {
        return new medipharm.models.view.MedicineView(medicine.getId(), medicine.getName(),
                medicine.getStrength(), medicine.getDosageForm(), medicine.getBatch(), medicine.getExpiry(),
                medicine.getStock(), medicine.getLowStockLevel(), medicine.getPriceCents(),
                medicine.getCostPriceCents(), medicine.getBarcode(), medicine.getCategory());
    }

    public static List<Medicine> medicines(int page, int pageSize) throws SQLException {
        return MedicineDAO.getMedicinesPage(page, pageSize);
    }
    public static List<Medicine> search(String query, int page, int pageSize) throws SQLException {
        return MedicineDAO.searchMedicinePage(query, page, pageSize);
    }
    public static long countMedicines(String query) throws SQLException {
        return MedicineDAO.countMedicines(query);
    }
    public static List<Medicine> search(String query) throws SQLException { return MedicineDAO.searchMedicine(query); }
    public static List<Medicine> findByBarcode(String barcode) throws SQLException { return MedicineDAO.findByBarcode(barcode); }
    public static List<Medicine> lowStock() throws SQLException { return MedicineDAO.lowStock(); }
    public static List<Medicine> dispensableMedicines() throws SQLException {
        LocalDate today=LocalDate.now();
        return medicines().stream().filter(m->m.getStock()>0&&isUnexpired(m.getExpiry(),today)).toList();
    }
    /**
     * Groups batch rows into one medicine choice for the dispensing screen.
     * The first row in each group is the earliest-expiring eligible batch;
     * the service rechecks and allocates stock transactionally at dispense time.
     */
    public static List<DispensableMedicine> dispensableProducts() throws SQLException {
        LocalDate today = LocalDate.now();
        Map<String, ProductStock> grouped = new LinkedHashMap<>();
        for (Medicine medicine : medicines()) {
            if (medicine.getStock() <= 0 || !isUnexpired(medicine.getExpiry(), today)) continue;
            String name = keyPart(medicine.getName());
            String strength = keyPart(medicine.getStrength());
            String dosageForm = keyPart(medicine.getDosageForm());
            String key = name + "\u001f" + strength + "\u001f" + dosageForm;
            ProductStock stock = grouped.get(key);
            if (stock == null) {
                grouped.put(key, new ProductStock(medicine.getId(), medicine.getName(),
                        medicine.getStrength(), medicine.getDosageForm(), medicine.getStock(), medicine.getExpiry()));
            } else {
                stock.availableStock = Math.addExact(stock.availableStock, medicine.getStock());
                if (LocalDate.parse(medicine.getExpiry()).isBefore(LocalDate.parse(stock.nextExpiry))) {
                    stock.id = medicine.getId();
                    stock.nextExpiry = medicine.getExpiry();
                }
            }
        }
        return grouped.values().stream()
                .map(ProductStock::toDispensableMedicine)
                .toList();
    }

    private static String keyPart(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static final class ProductStock {
        private int id;
        private final String name;
        private final String strength;
        private final String dosageForm;
        private int availableStock;
        private String nextExpiry;

        private ProductStock(int id, String name, String strength, String dosageForm,
                             int availableStock, String nextExpiry) {
            this.id = id;
            this.name = name;
            this.strength = strength;
            this.dosageForm = dosageForm;
            this.availableStock = availableStock;
            this.nextExpiry = nextExpiry;
        }

        private DispensableMedicine toDispensableMedicine() {
            return new DispensableMedicine(id, name, strength, dosageForm, availableStock, nextExpiry);
        }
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
        // Validate user input before reading persisted alert settings so invalid forms
        // are consistently reported as validation errors even if settings storage is unavailable.
        if(expiry==null)throw new IllegalArgumentException("Select the expiry date.");
        if(expiry.isBefore(LocalDate.now()))throw new IllegalArgumentException("Expiry date cannot be in the past.");
        long sellingPriceCents=Money.toMinorUnits(sellingPriceText);
        long buyingPriceCents=Money.toMinorUnits(buyingPriceText);
        parsePositiveInteger(stockText,"Stock amount");
        if(sellingPriceCents<=0)throw new IllegalArgumentException("Selling price must be greater than zero.");
        if(buyingPriceCents<0)throw new IllegalArgumentException("Buying price cannot be negative.");
        if(batch==null||batch.isBlank())throw new IllegalArgumentException("Enter the batch number.");
        if(dosageForm==null||dosageForm.isBlank())throw new IllegalArgumentException("Select a dosage form.");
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
        if(buyingPriceCents<0)throw new IllegalArgumentException("Buying price cannot be negative.");
        if(batch==null||batch.isBlank())throw new IllegalArgumentException("Enter the batch number.");
        if(dosageForm==null||dosageForm.isBlank())throw new IllegalArgumentException("Select a dosage form.");
        Medicine medicine=new Medicine(0,name==null||name.isBlank()?"Unspecified medicine":name.trim(),
                blank(strength),Money.fromMinorUnits(sellingPriceCents),stock,"",batch.trim(),expiry.toString(),
                null,blank(barcode),blank(category),Money.fromMinorUnits(buyingPriceCents),dosageForm.trim());
        TransactionManager.run(connection->{MedicineDAO.add(connection,medicine,lowStockThreshold);return null;});
    }

    /** Typed alternative for controller boundaries; validation and system failures stay distinct. */
    public static ServiceResult<Void> addFromFormResult(String name,String strength,String sellingPriceText,String stockText,
                                   String batch,LocalDate expiry,String barcode,String category,
                                   String buyingPriceText,String dosageForm) {
        return ServiceResult.capture(() -> {
            addFromForm(name,strength,sellingPriceText,stockText,batch,expiry,barcode,category,buyingPriceText,dosageForm);
            return null;
        });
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
