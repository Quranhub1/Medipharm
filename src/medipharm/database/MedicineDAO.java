package medipharm.database;

import medipharm.config.Database;
import medipharm.models.Medicine;
import java.sql.*;
import java.util.*;

public final class MedicineDAO {
    private MedicineDAO() {}

    public static List<Medicine> getAllMedicines() throws SQLException {
        List<Medicine> list = new ArrayList<>();
        String sql = "SELECT id,name,strength,price,stock,voucher,batch,expiry,entry_date FROM medicines ORDER BY name,batch";
        try (Connection c = Database.getConnection(); PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) list.add(map(rs));
        }
        return list;
    }

    public static void add(Medicine m) throws SQLException {
        String sql="INSERT INTO medicines(name,strength,price,stock,voucher,batch,expiry,entry_date) VALUES(?,?,?,?,?,?,?,COALESCE(?,CURRENT_DATE))";
        try(Connection c=Database.getConnection(); PreparedStatement ps=c.prepareStatement(sql)){
            ps.setString(1,m.getName()); ps.setString(2,m.getStrength()); ps.setDouble(3,m.getPrice()); ps.setInt(4,m.getStock()); ps.setString(5,m.getVoucher()); ps.setString(6,m.getBatch()); ps.setString(7,m.getExpiry()); ps.setString(8,m.getEntryDate()); ps.executeUpdate();
        }
    }

    public static void updateStock(int id,int quantity) throws SQLException {
        try(Connection c=Database.getConnection(); PreparedStatement ps=c.prepareStatement("UPDATE medicines SET stock=stock+? WHERE id=? AND stock+? >= 0")) { ps.setInt(1,quantity); ps.setInt(2,id); ps.setInt(3,quantity); if(ps.executeUpdate()!=1) throw new SQLException("Insufficient stock or medicine not found"); }
    }

    private static Medicine map(ResultSet rs) throws SQLException { return new Medicine(rs.getInt(1),rs.getString(2),rs.getString(3),rs.getDouble(4),rs.getInt(5),rs.getString(6),rs.getString(7),rs.getString(8),rs.getString(9)); }
}
