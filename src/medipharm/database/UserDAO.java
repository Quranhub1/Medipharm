package medipharm.database;

import medipharm.config.Database;
import medipharm.models.User;
import medipharm.security.PasswordHasher;
import java.sql.*;
import java.util.*;

public final class UserDAO {
    private UserDAO(){}
    public static User authenticate(String username,String password)throws SQLException{
        String sql="SELECT id,username,role,active,password_hash,password_salt,must_change_password FROM users WHERE username=? AND active=1";
        try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setString(1,username==null?"":username.trim());try(ResultSet r=p.executeQuery()){if(!r.next()||!PasswordHasher.verify(password,r.getString("password_salt"),r.getString("password_hash")))return null;return new User(r.getInt("id"),r.getString("username"),r.getString("role"),r.getInt("active")==1,r.getInt("must_change_password")==1);}}
    }
    public static List<User> listUsers()throws SQLException{List<User> out=new ArrayList<>();try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement("SELECT id,username,role,active,must_change_password FROM users ORDER BY username");ResultSet r=p.executeQuery()){while(r.next())out.add(new User(r.getInt(1),r.getString(2),r.getString(3),r.getInt(4)==1,r.getInt(5)==1));}return out;}
    public static void createUser(String username,String password,String role,String actor)throws SQLException{
        if(username==null||!username.matches("[A-Za-z0-9._-]{3,40}"))throw new IllegalArgumentException("Username must be 3–40 characters (letters, numbers, dot, underscore or hyphen).");
        if(password==null||password.length()<10)throw new IllegalArgumentException("Initial password must contain at least 10 characters.");
        if(!Set.of("ADMIN","PHARMACIST","CASHIER").contains(role))throw new IllegalArgumentException("Select a valid role.");
        String salt=PasswordHasher.newSalt(),hash=PasswordHasher.hash(password,salt);
        try(Connection c=Database.getConnection()){c.setAutoCommit(false);try{try(PreparedStatement p=c.prepareStatement("INSERT INTO users(username,password_hash,password_salt,role,active,must_change_password) VALUES(?,?,?,?,1,1)")){p.setString(1,username.trim());p.setString(2,hash);p.setString(3,salt);p.setString(4,role);p.executeUpdate();}audit(c,actor,"USER_CREATED","username="+username+"; role="+role);c.commit();}catch(Exception e){c.rollback();if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException(e);}}
    }
    public static void setActive(int userId,boolean active,String actor)throws SQLException{
        try(Connection c=Database.getConnection()){c.setAutoCommit(false);try{
            String role;int current;try(PreparedStatement p=c.prepareStatement("SELECT role,active FROM users WHERE id=?")){p.setInt(1,userId);try(ResultSet r=p.executeQuery()){if(!r.next())throw new SQLException("User not found.");role=r.getString(1);current=r.getInt(2);}}
            if(current==(active?1:0)){c.commit();return;}
            if(!active&&"ADMIN".equalsIgnoreCase(role)){try(PreparedStatement p=c.prepareStatement("SELECT COUNT(*) FROM users WHERE role='ADMIN' AND active=1");ResultSet r=p.executeQuery()){if(r.next()&&r.getInt(1)<=1)throw new SQLException("The last active administrator cannot be deactivated.");}}
            try(PreparedStatement p=c.prepareStatement("UPDATE users SET active=? WHERE id=?")){p.setInt(1,active?1:0);p.setInt(2,userId);p.executeUpdate();}
            audit(c,actor,active?"USER_ACTIVATED":"USER_DEACTIVATED","user_id="+userId);c.commit();
        }catch(Exception e){c.rollback();if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException(e);}}
    }
    public static void resetPassword(int userId,String newPassword,String actor)throws SQLException{
        if(newPassword==null||newPassword.length()<10)throw new IllegalArgumentException("Password must contain at least 10 characters.");String salt=PasswordHasher.newSalt(),hash=PasswordHasher.hash(newPassword,salt);
        try(Connection c=Database.getConnection()){c.setAutoCommit(false);try{try(PreparedStatement p=c.prepareStatement("UPDATE users SET password_hash=?,password_salt=?,must_change_password=1 WHERE id=?")){p.setString(1,hash);p.setString(2,salt);p.setInt(3,userId);if(p.executeUpdate()!=1)throw new SQLException("User not found.");}audit(c,actor,"USER_PASSWORD_RESET","user_id="+userId);c.commit();}catch(Exception e){c.rollback();if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException(e);}}
    }
    public static void changePassword(int userId,String currentPassword,String newPassword)throws SQLException{
        if(currentPassword==null||currentPassword.isEmpty())throw new IllegalArgumentException("Enter your current password.");
        if(newPassword==null||newPassword.length()<10)throw new IllegalArgumentException("The new password must contain at least 10 characters.");
        if(newPassword.equals(currentPassword))throw new IllegalArgumentException("Choose a password different from your current password.");
        try(Connection c=Database.getConnection()){c.setAutoCommit(false);try{
            String username,salt,hash;try(PreparedStatement p=c.prepareStatement("SELECT username,password_hash,password_salt FROM users WHERE id=? AND active=1")){p.setInt(1,userId);try(ResultSet r=p.executeQuery()){if(!r.next())throw new SQLException("The account was not found or is inactive.");username=r.getString(1);hash=r.getString(2);salt=r.getString(3);}}
            if(!PasswordHasher.verify(currentPassword,salt,hash))throw new IllegalArgumentException("The current password is incorrect.");
            String newSalt=PasswordHasher.newSalt();try(PreparedStatement p=c.prepareStatement("UPDATE users SET password_hash=?,password_salt=?,must_change_password=0 WHERE id=? AND active=1")){p.setString(1,PasswordHasher.hash(newPassword,newSalt));p.setString(2,newSalt);p.setInt(3,userId);if(p.executeUpdate()!=1)throw new SQLException("The password could not be updated.");}
            audit(c,username,"PASSWORD_CHANGED","User changed their own password.");c.commit();
        }catch(Exception e){c.rollback();if(e instanceof SQLException se)throw se;if(e instanceof IllegalArgumentException ia)throw ia;throw new SQLException("Password change failed.",e);}}
    }
    private static void audit(Connection c,String user,String action,String details)throws SQLException{try(PreparedStatement p=c.prepareStatement("INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")){p.setString(1,user);p.setString(2,action);p.setString(3,details);p.executeUpdate();}}
}
