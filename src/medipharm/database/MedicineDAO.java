package medipharm.database;

import medipharm.config.Database;
import medipharm.models.Medicine;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

public final class MedicineDAO {
    private MedicineDAO() {}
    private static final String SELECT = "SELECT id,name,strength,price,stock,voucher,batch,expiry,entry_date,barcode,category,cost_price,dosage_form,price_cents,cost_price_cents,low_stock_level FROM medicines WHERE deleted_at IS NULL";
    private static final String FEFO = " ORDER BY name,CASE WHEN expiry IS NULL OR expiry='' THEN 1 ELSE 0 END,date(expiry),batch,id";

    public static List<Medicine> getAllMedicines() throws SQLException { return query(SELECT + FEFO, null); }

    /** Loads one zero-based page of active medicine batches. */
    public static List<Medicine> getMedicinesPage(int page, int pageSize) throws SQLException {
        validatePage(page, pageSize);
        long offset = Math.multiplyExact((long) page, pageSize);
        return query(SELECT + FEFO + " LIMIT ? OFFSET ?", p -> {
            p.setInt(1, pageSize);
            p.setLong(2, offset);
        });
    }

    /** Searches active batches and returns only the requested page. */
    public static List<Medicine> searchMedicinePage(String term, int page, int pageSize) throws SQLException {
        validatePage(page, pageSize);
        String q = "%" + (term == null ? "" : term.trim()) + "%";
        long offset = Math.multiplyExact((long) page, pageSize);
        return query(SELECT + " AND (name LIKE ? OR strength LIKE ? OR batch LIKE ? OR barcode LIKE ?)"
                        + FEFO + " LIMIT ? OFFSET ?",
                p -> {
                    for (int i = 1; i <= 4; i++) p.setString(i, q);
                    p.setInt(5, pageSize);
                    p.setLong(6, offset);
                });
    }

    /** Counts active batches, optionally applying the same inventory search filter. */
    public static long countMedicines(String term) throws SQLException {
        boolean searching = term != null && !term.isBlank();
        String sql = "SELECT COUNT(*) FROM medicines WHERE deleted_at IS NULL"
                + (searching ? " AND (name LIKE ? OR strength LIKE ? OR batch LIKE ? OR barcode LIKE ?)" : "");
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(sql)) {
            if (searching) {
                String q = "%" + term.trim() + "%";
                for (int i = 1; i <= 4; i++) p.setString(i, q);
            }
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? r.getLong(1) : 0L;
            }
        }
    }

    private static void validatePage(int page, int pageSize) {
        if (page < 0) throw new IllegalArgumentException("Page index cannot be negative.");
        if (pageSize < 1 || pageSize > 500)
            throw new IllegalArgumentException("Page size must be between 1 and 500.");
    }

    public static List<Medicine> searchMedicine(String term) throws SQLException {
        String q = "%" + (term == null ? "" : term.trim()) + "%";
        return query(SELECT + " AND (name LIKE ? OR strength LIKE ? OR batch LIKE ? OR barcode LIKE ?)" + FEFO,
                p -> { for (int i=1;i<=4;i++) p.setString(i,q); });
    }

    /** Exact barcode lookup, returning matching stock batches in FEFO order. */
    public static List<Medicine> findByBarcode(String barcode) throws SQLException {
        if (barcode == null || barcode.isBlank()) return List.of();
        return query(SELECT + " AND barcode=? COLLATE NOCASE" + FEFO,
                p -> p.setString(1, barcode.trim()));
    }

    public static void add(Medicine medicine) throws SQLException { add(medicine, 10); }
    public static void add(Medicine medicine, int lowStockLevel) throws SQLException {
        try (Connection c=Database.getConnection()) { add(c,medicine,lowStockLevel); }
    }
    public static void add(Connection c, Medicine m, int lowStockLevel) throws SQLException {
        validate(m);
        if (lowStockLevel < 1 || lowStockLevel > 100000)
            throw new IllegalArgumentException("Low-stock threshold must be between 1 and 100000 units.");
        String sql = "INSERT INTO medicines(name,strength,price,stock,voucher,batch,expiry,entry_date,barcode,category,cost_price,dosage_form,low_stock_level,price_cents,cost_price_cents) VALUES(?,?,?,?,?,?,?,COALESCE(?,CURRENT_DATE),?,?,?,?,?,?,?)";
        try (PreparedStatement p=c.prepareStatement(sql)) {
            p.setString(1,optionalName(m.getName()));p.setString(2,blank(m.getStrength()));p.setDouble(3,m.getPrice());
            p.setInt(4,m.getStock());p.setString(5,blank(m.getVoucher()));p.setString(6,m.getBatch().trim());
            p.setString(7,m.getExpiry());p.setString(8,m.getEntryDate());p.setString(9,blank(m.getBarcode()));
            p.setString(10,blank(m.getCategory()));p.setDouble(11,m.getCostPrice());p.setString(12,m.getDosageForm().trim());
            p.setInt(13,lowStockLevel);p.setLong(14,m.getPriceCents());p.setLong(15,m.getCostPriceCents());p.executeUpdate();
        }
    }

    public static void update(Medicine medicine) throws SQLException {
        try(Connection c=Database.getConnection()){update(c,medicine);}
    }
    public static void update(Connection c, Medicine m) throws SQLException {
        validate(m);
        String sql="UPDATE medicines SET name=?,strength=?,price=?,stock=?,voucher=?,batch=?,expiry=?,barcode=?,category=?,cost_price=?,dosage_form=?,price_cents=?,cost_price_cents=? WHERE id=? AND deleted_at IS NULL";
        try(PreparedStatement p=c.prepareStatement(sql)){
            p.setString(1,optionalName(m.getName()));p.setString(2,blank(m.getStrength()));p.setDouble(3,m.getPrice());
            p.setInt(4,m.getStock());p.setString(5,blank(m.getVoucher()));p.setString(6,m.getBatch().trim());
            p.setString(7,m.getExpiry());p.setString(8,blank(m.getBarcode()));p.setString(9,blank(m.getCategory()));
            p.setDouble(10,m.getCostPrice());p.setString(11,m.getDosageForm().trim());p.setLong(12,m.getPriceCents());
            p.setLong(13,m.getCostPriceCents());p.setInt(14,m.getId());
            if(p.executeUpdate()!=1)throw new SQLException("Medicine not found or archived.");
        }
    }

    public static void delete(int id) throws SQLException {
        try(Connection c=Database.getConnection()){delete(c,id);}
    }
    public static void delete(Connection c,int id) throws SQLException {
        try(PreparedStatement p=c.prepareStatement("UPDATE medicines SET deleted_at=CURRENT_TIMESTAMP WHERE id=? AND deleted_at IS NULL")){
            p.setInt(1,id);if(p.executeUpdate()!=1)throw new SQLException("Medicine not found or already archived.");
        }
    }

    public static void updateStock(int id,int delta) throws SQLException {
        try(Connection c=Database.getConnection()){updateStock(c,id,delta);}
    }
    public static void updateStock(Connection c,int id,int delta) throws SQLException {
        try(PreparedStatement p=c.prepareStatement("UPDATE medicines SET stock=stock+? WHERE id=? AND stock+?>=0 AND deleted_at IS NULL")){
            p.setInt(1,delta);p.setInt(2,id);p.setInt(3,delta);
            if(p.executeUpdate()!=1)throw new SQLException("Medicine not found or insufficient stock.");
        }
    }

    public static List<Medicine> lowStock() throws SQLException { return query(SELECT+" AND stock<=low_stock_level"+FEFO,null); }
    public static List<Medicine> expiringWithin(int days) throws SQLException {
        if(days<0)throw new IllegalArgumentException("Days cannot be negative.");
        return query(SELECT+" AND expiry IS NOT NULL AND date(expiry)<=date('now','+'||?||' days')"+FEFO,p->p.setInt(1,days));
    }

    private interface Binder { void bind(PreparedStatement p) throws SQLException; }
    private static List<Medicine> query(String sql,Binder binder)throws SQLException{
        List<Medicine> list=new ArrayList<>();
        try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement(sql)){
            if(binder!=null)binder.bind(p);
            try(ResultSet r=p.executeQuery()){
                while(r.next()){
                    Medicine m=new Medicine(r.getInt("id"),r.getString("name"),r.getString("strength"),
                            r.getDouble("price"),r.getInt("stock"),r.getString("voucher"),r.getString("batch"),
                            r.getString("expiry"),r.getString("entry_date"),r.getString("barcode"),r.getString("category"),
                            r.getDouble("cost_price"),r.getString("dosage_form"));
                    m.setPriceCents(r.getLong("price_cents"));m.setCostPriceCents(r.getLong("cost_price_cents"));
                    m.setLowStockLevel(r.getInt("low_stock_level"));list.add(m);
                }
            }
        }
        return list;
    }

    private static void validate(Medicine m){
        if(m==null)throw new IllegalArgumentException("Medicine details are required.");
        if(!Double.isFinite(m.getPrice())||m.getPrice()<=0)throw new IllegalArgumentException("Selling price must be greater than zero.");
        if(!Double.isFinite(m.getCostPrice())||m.getCostPrice()<=0)throw new IllegalArgumentException("Buying price must be greater than zero.");
        if(m.getStock()<=0)throw new IllegalArgumentException("Stock amount must be a whole number greater than zero.");
        if(blank(m.getBatch())==null)throw new IllegalArgumentException("Batch number is required.");
        if(blank(m.getDosageForm())==null)throw new IllegalArgumentException("Dosage form is required.");
        if(blank(m.getExpiry())==null)throw new IllegalArgumentException("Expiry date is required.");
        try{LocalDate expiry=LocalDate.parse(m.getExpiry().trim());if(expiry.isBefore(LocalDate.now()))throw new IllegalArgumentException("Expiry date cannot be in the past.");}
        catch(DateTimeParseException e){throw new IllegalArgumentException("Expiry date must use a valid YYYY-MM-DD date.");}
    }
    private static String optionalName(String value){return blank(value)==null?"Unspecified medicine":value.trim();}
    private static String blank(String value){return value==null||value.isBlank()?null:value.trim();}
}
