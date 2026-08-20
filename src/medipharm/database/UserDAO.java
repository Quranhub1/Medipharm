package medipharm.database;
import medipharm.config.Database;
import medipharm.models.User;
import java.sql.*;
public final class UserDAO {
 private UserDAO(){}
 public static User authenticate(String username,String password) throws SQLException { String sql="SELECT id,username,role,active FROM users WHERE username=? AND password=? AND active=1"; try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setString(1,username);p.setString(2,password);try(ResultSet r=p.executeQuery()){return r.next()?new User(r.getInt(1),r.getString(2),r.getString(3),r.getInt(4)==1):null;}}}
}
