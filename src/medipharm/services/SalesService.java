package medipharm.services;

import medipharm.config.Database;
import medipharm.models.SaleLine;
import medipharm.models.User;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class SalesService {
    private SalesService(){}
    public record CheckoutResult(long saleId,String receiptNo,double subtotal,double discount,double total,double paid,double change){}
    public record SaleRecord(long id,String receiptNo,String cashier,double total,String paymentMethod,String status,String createdAt){}
    public static CheckoutResult checkout(User cashier,List<SaleLine> cart,double discount,double amountPaid,String paymentMethod)throws SQLException{
        if(cashier==null||!cashier.active)throw new IllegalArgumentException("An active cashier session is required.");
        if(cart==null||cart.isEmpty())throw new IllegalArgumentException("The cart is empty.");
        if(paymentMethod==null||paymentMethod.isBlank())throw new IllegalArgumentException("Select a payment method.");
        if(discount<0||amountPaid<0)throw new IllegalArgumentException("Discount and amount paid cannot be negative.");
        try(Connection c=Database.getConnection()){
            c.setAutoCommit(false);
            try{
                double subtotal=0;
                for(SaleLine line:cart){
                    if(line.getQuantity()<=0)throw new IllegalArgumentException("Item quantity must be positive.");
                    try(PreparedStatement p=c.prepareStatement("SELECT name,strength,batch,price,stock,expiry FROM medicines WHERE id=?")){
                        p.setInt(1,line.getMedicineId());try(ResultSet r=p.executeQuery()){
                            if(!r.next())throw new SQLException("A cart medicine no longer exists.");
                            if(r.getInt("stock")<line.getQuantity())throw new SQLException("Insufficient stock for "+r.getString("name")+". Available: "+r.getInt("stock"));
                            String expiry=r.getString("expiry");if(expiry!=null&&!expiry.isBlank()&&LocalDate.parse(expiry.length()>=10?expiry.substring(0,10):expiry).isBefore(LocalDate.now()))throw new SQLException("Expired stock cannot be sold: "+r.getString("name")+" (batch "+r.getString("batch")+")");
                            subtotal+=line.getQuantity()*r.getDouble("price");
                        }
                    }
                }
                if(discount>subtotal)throw new IllegalArgumentException("Discount cannot exceed the subtotal.");
                double total=round(subtotal-discount);if(amountPaid+0.000001<total)throw new IllegalArgumentException("Amount paid is less than the total.");
                double change=round(amountPaid-total);String receipt="MP-"+LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)+"-"+UUID.randomUUID().toString().substring(0,8).toUpperCase(Locale.ROOT);
                long id;
                try(PreparedStatement p=c.prepareStatement("INSERT INTO sales(receipt_no,cashier_user_id,cashier_username,subtotal,discount,total,amount_paid,change_due,payment_method,status) VALUES(?,?,?,?,?,?,?,?,?,'COMPLETED')",Statement.RETURN_GENERATED_KEYS)){
                    p.setString(1,receipt);p.setInt(2,cashier.id);p.setString(3,cashier.username);p.setDouble(4,round(subtotal));p.setDouble(5,round(discount));p.setDouble(6,total);p.setDouble(7,round(amountPaid));p.setDouble(8,change);p.setString(9,paymentMethod);p.executeUpdate();try(ResultSet k=p.getGeneratedKeys()){if(!k.next())throw new SQLException("Could not create sale record.");id=k.getLong(1);}
                }
                for(SaleLine line:cart){
                    String name,strength,batch;double price;
                    try(PreparedStatement p=c.prepareStatement("SELECT name,strength,batch,price FROM medicines WHERE id=?")){p.setInt(1,line.getMedicineId());try(ResultSet r=p.executeQuery()){if(!r.next())throw new SQLException("Medicine not found.");name=r.getString(1);strength=r.getString(2);batch=r.getString(3);price=r.getDouble(4);}}
                    try(PreparedStatement p=c.prepareStatement("UPDATE medicines SET stock=stock-? WHERE id=? AND stock>=?")){p.setInt(1,line.getQuantity());p.setInt(2,line.getMedicineId());p.setInt(3,line.getQuantity());if(p.executeUpdate()!=1)throw new SQLException("Stock changed during checkout. Refresh and retry.");}
                    try(PreparedStatement p=c.prepareStatement("INSERT INTO sale_items(sale_id,medicine_id,medicine_name,strength,batch,quantity,unit_price,line_total) VALUES(?,?,?,?,?,?,?,?)")){p.setLong(1,id);p.setInt(2,line.getMedicineId());p.setString(3,name);p.setString(4,strength);p.setString(5,batch);p.setInt(6,line.getQuantity());p.setDouble(7,price);p.setDouble(8,round(price*line.getQuantity()));p.executeUpdate();}
                }
                try(PreparedStatement p=c.prepareStatement("INSERT INTO sale_payments(sale_id,payment_method,amount) VALUES(?,?,?)")){p.setLong(1,id);p.setString(2,paymentMethod);p.setDouble(3,total);p.executeUpdate();}
                audit(c,cashier.username,"POS_SALE","sale_id="+id+"; receipt="+receipt+"; total="+total);
                c.commit();return new CheckoutResult(id,receipt,round(subtotal),round(discount),total,round(amountPaid),change);
            }catch(Exception e){c.rollback();if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException("Checkout failed.",e);}
        }
    }
    public static List<SaleRecord> salesBetween(LocalDate from,LocalDate to)throws SQLException{
        List<SaleRecord> out=new ArrayList<>();String sql="SELECT id,receipt_no,cashier_username,total,payment_method,status,created_at FROM sales WHERE date(created_at)>=date(?) AND date(created_at)<=date(?) ORDER BY created_at DESC";
        try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setString(1,from.toString());p.setString(2,to.toString());try(ResultSet r=p.executeQuery()){while(r.next())out.add(new SaleRecord(r.getLong(1),r.getString(2),r.getString(3),r.getDouble(4),r.getString(5),r.getString(6),r.getString(7)));}}return out;
    }
    public static String receipt(long id)throws SQLException{
        StringBuilder b=new StringBuilder();try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement("SELECT receipt_no,cashier_username,subtotal,discount,total,amount_paid,change_due,payment_method,created_at FROM sales WHERE id=?")){p.setLong(1,id);try(ResultSet r=p.executeQuery()){if(!r.next())throw new SQLException("Receipt not found.");b.append("MEDIPHARM\nPHARMACY SALES RECEIPT\n").append("Receipt: ").append(r.getString(1)).append("\nDate: ").append(r.getString(9)).append("\nCashier: ").append(r.getString(2)).append("\n--------------------------------\n");b.append(String.format(Locale.ROOT,"%-24s %4s %10s%n","ITEM","QTY","TOTAL"));}}
        try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement("SELECT medicine_name,strength,quantity,unit_price,line_total FROM sale_items WHERE sale_id=?")){p.setLong(1,id);try(ResultSet r=p.executeQuery()){while(r.next())b.append(r.getString(1)).append(r.getString(2)==null?"":" "+r.getString(2)).append("\n  ").append(r.getInt(3)).append(" x ").append(String.format(Locale.ROOT,"%.2f",r.getDouble(4))).append(" = ").append(String.format(Locale.ROOT,"%.2f",r.getDouble(5))).append("\n");}}
        try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement("SELECT subtotal,discount,total,amount_paid,change_due,payment_method FROM sales WHERE id=?")){p.setLong(1,id);try(ResultSet r=p.executeQuery()){if(r.next())b.append("--------------------------------\nSubtotal: ").append(String.format(Locale.ROOT,"%.2f",r.getDouble(1))).append("\nDiscount: ").append(String.format(Locale.ROOT,"%.2f",r.getDouble(2))).append("\nTOTAL: ").append(String.format(Locale.ROOT,"%.2f",r.getDouble(3))).append("\nPaid: ").append(String.format(Locale.ROOT,"%.2f",r.getDouble(4))).append("\nChange: ").append(String.format(Locale.ROOT,"%.2f",r.getDouble(5))).append("\nPayment: ").append(r.getString(6)).append("\n\nThank you.\n");}}
        return b.toString();
    }
    public static double salesTotal(LocalDate from,LocalDate to)throws SQLException{try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement("SELECT COALESCE(SUM(total),0) FROM sales WHERE status='COMPLETED' AND date(created_at) BETWEEN date(?) AND date(?)")){p.setString(1,from.toString());p.setString(2,to.toString());try(ResultSet r=p.executeQuery()){return r.next()?r.getDouble(1):0;}}}
    public static long salesCount(LocalDate from,LocalDate to)throws SQLException{try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement("SELECT COUNT(*) FROM sales WHERE status='COMPLETED' AND date(created_at) BETWEEN date(?) AND date(?)")){p.setString(1,from.toString());p.setString(2,to.toString());try(ResultSet r=p.executeQuery()){return r.next()?r.getLong(1):0;}}}
    private static void audit(Connection c,String user,String action,String details)throws SQLException{try(PreparedStatement p=c.prepareStatement("INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")){p.setString(1,user);p.setString(2,action);p.setString(3,details);p.executeUpdate();}}
    private static double round(double n){return Math.round(n*100.0)/100.0;}
}
