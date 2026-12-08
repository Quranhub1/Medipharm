package medipharm.services;

import medipharm.config.Database;
import medipharm.models.Supplier;
import java.sql.*;
import java.util.*;

public final class PurchasingService {
    private PurchasingService(){}
    public static List<Supplier> suppliers()throws SQLException{List<Supplier> out=new ArrayList<>();try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement("SELECT id,name,phone FROM suppliers ORDER BY name");ResultSet r=p.executeQuery()){while(r.next())out.add(new Supplier(r.getInt(1),r.getString(2),r.getString(3)));}return out;}
    public static void addSupplier(String name,String contact,String phone,String email,String address)throws SQLException{if(name==null||name.isBlank())throw new IllegalArgumentException("Supplier name is required.");try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement("INSERT INTO suppliers(name,contact_person,phone,email,address) VALUES(?,?,?,?,?)")){p.setString(1,name.trim());p.setString(2,blank(contact));p.setString(3,blank(phone));p.setString(4,blank(email));p.setString(5,blank(address));p.executeUpdate();}}
    public static long receive(int supplierId,String invoice,int medicineId,int quantity,double unitCost,String username)throws SQLException{
        if(supplierId<=0||medicineId<=0)throw new IllegalArgumentException("Select a supplier and medicine.");if(quantity<=0||!Double.isFinite(unitCost)||unitCost<=0)throw new IllegalArgumentException("Quantity and unit cost must be greater than zero; cost must be a valid amount.");
        try(Connection c=Database.getConnection()){c.setAutoCommit(false);try{
            int oldStock;double oldCost;
            try(PreparedStatement p=c.prepareStatement("SELECT stock,cost_price FROM medicines WHERE id=? AND deleted_at IS NULL")){p.setInt(1,medicineId);try(ResultSet r=p.executeQuery()){if(!r.next())throw new SQLException("Medicine not found.");oldStock=r.getInt("stock");oldCost=r.getDouble("cost_price");}}
            // Moving weighted-average cost; never invent a cost for unknown opening stock.
            double averageCost=oldStock==0?unitCost:(oldCost>0?roundCost(((oldStock*oldCost)+(quantity*unitCost))/(oldStock+quantity)):0);
            try(PreparedStatement p=c.prepareStatement("UPDATE medicines SET stock=stock+?,cost_price=? WHERE id=? AND deleted_at IS NULL")){p.setInt(1,quantity);p.setDouble(2,averageCost);p.setInt(3,medicineId);if(p.executeUpdate()!=1)throw new SQLException("Medicine not found.");}
            long id;try(PreparedStatement p=c.prepareStatement("INSERT INTO purchases(supplier_id,invoice_number,medicine_id,quantity,unit_cost,received_by) VALUES(?,?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS)){p.setInt(1,supplierId);p.setString(2,blank(invoice));p.setInt(3,medicineId);p.setInt(4,quantity);p.setDouble(5,unitCost);p.setString(6,username);p.executeUpdate();try(ResultSet r=p.getGeneratedKeys()){if(!r.next())throw new SQLException("Purchase was not recorded.");id=r.getLong(1);}}
            try(PreparedStatement p=c.prepareStatement("INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")){p.setString(1,username);p.setString(2,"STOCK_RECEIVED");p.setString(3,"purchase_id="+id+"; medicine_id="+medicineId+"; quantity="+quantity+"; unit_cost="+unitCost);p.executeUpdate();}
            c.commit();return id;
        }catch(Exception e){c.rollback();if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException(e);}}}
    public static List<medipharm.models.PurchaseRecord> recentPurchases(int limit)throws SQLException{List<medipharm.models.PurchaseRecord> out=new ArrayList<>();String sql="SELECT p.purchased_at,COALESCE(p.invoice_number,''),COALESCE(s.name,'Unspecified'),m.name,p.quantity,p.unit_cost,COALESCE(p.received_by,'') FROM purchases p JOIN medicines m ON m.id=p.medicine_id LEFT JOIN suppliers s ON s.id=p.supplier_id ORDER BY p.purchased_at DESC LIMIT ?";try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,Math.max(1,Math.min(limit,500)));try(ResultSet r=p.executeQuery()){while(r.next())out.add(new medipharm.models.PurchaseRecord(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getInt(5),r.getDouble(6),r.getString(7)));}}return out;}
    private static double roundCost(double value){return Math.round(value*10000.0)/10000.0;}
    private static String blank(String s){return s==null||s.isBlank()?null:s.trim();}
}
