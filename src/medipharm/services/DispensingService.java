package medipharm.services;

import medipharm.config.Database;
import java.sql.*;
import java.time.LocalDate;

public final class DispensingService {
    private DispensingService(){}
    public static long dispense(int medicineId,Long patientId,int quantity,String user,String diagnosis,String prescriptionRef)throws SQLException{
        if(quantity<=0)throw new IllegalArgumentException("Quantity must be greater than zero");
        try(Connection c=Database.getConnection()){c.setAutoCommit(false);try{
            double price;Double unitCost;String expiry;
            try(PreparedStatement p=c.prepareStatement("SELECT price,cost_price,stock,expiry,name,batch FROM medicines WHERE id=? AND deleted_at IS NULL")){p.setInt(1,medicineId);try(ResultSet r=p.executeQuery()){if(!r.next())throw new SQLException("Medicine not found");if(r.getInt("stock")<quantity)throw new SQLException("Insufficient stock");expiry=r.getString("expiry");if(expiry!=null&&!expiry.isBlank()&&LocalDate.parse(expiry.length()>=10?expiry.substring(0,10):expiry).isBefore(LocalDate.now()))throw new SQLException("Expired stock cannot be dispensed: "+r.getString("name")+" (batch "+r.getString("batch")+")");price=r.getDouble("price");double recordedCost=r.getDouble("cost_price");unitCost=recordedCost>0?recordedCost:null;}}
            try(PreparedStatement p=c.prepareStatement("UPDATE medicines SET stock=stock-? WHERE id=? AND stock>=? AND deleted_at IS NULL")){p.setInt(1,quantity);p.setInt(2,medicineId);p.setInt(3,quantity);if(p.executeUpdate()!=1)throw new SQLException("Stock changed during dispensing; refresh and retry");}
            long id;try(PreparedStatement p=c.prepareStatement("INSERT INTO dispensing(medicine_id,patient_id,quantity,unit_price,total,dispensed_by,diagnosis,prescription_ref,unit_cost) VALUES(?,?,?,?,?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS)){p.setInt(1,medicineId);if(patientId==null)p.setNull(2,Types.INTEGER);else p.setLong(2,patientId);p.setInt(3,quantity);p.setDouble(4,price);p.setDouble(5,price*quantity);p.setString(6,user);p.setString(7,diagnosis);p.setString(8,prescriptionRef);if(unitCost==null)p.setNull(9,Types.REAL);else p.setDouble(9,unitCost);p.executeUpdate();try(ResultSet keys=p.getGeneratedKeys()){id=keys.next()?keys.getLong(1):-1;}}
            try(PreparedStatement p=c.prepareStatement("INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")){p.setString(1,user);p.setString(2,"DISPENSE");p.setString(3,"dispensing_id="+id+"; medicine_id="+medicineId+"; quantity="+quantity);p.executeUpdate();}
            c.commit();return id;
        }catch(Exception e){c.rollback();if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException(e);}}}
}
