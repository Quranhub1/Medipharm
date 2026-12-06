package medipharm.database;

import medipharm.config.Database;
import medipharm.models.User;
import medipharm.security.PasswordHasher;
import java.sql.*;

public final class UserDAO {
    private UserDAO() {}

    public static User authenticate(String username, String password) throws SQLException {
        String sql = "SELECT id,username,role,active,password_hash,password_salt FROM users WHERE username=? AND active=1";
        try (Connection c = Database.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, username == null ? "" : username.trim());
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) return null;
                if (!PasswordHasher.verify(password, r.getString("password_salt"), r.getString("password_hash")))
                    return null;
                return new User(r.getInt("id"), r.getString("username"), r.getString("role"), r.getInt("active") == 1);
            }
        }
    }

    public static void changePassword(int userId, String newPassword) throws SQLException {
        if (newPassword == null || newPassword.length() < 10)
            throw new IllegalArgumentException("Password must contain at least 10 characters");
        try (Connection c = Database.getConnection()) {
            changePassword(c, userId, newPassword);
        }
    }

    public static void changePassword(Connection c, int userId, String newPassword) throws SQLException {
        if (newPassword == null || newPassword.length() < 10)
            throw new IllegalArgumentException("Password must contain at least 10 characters");
        String salt = PasswordHasher.newSalt();
        String hash = PasswordHasher.hash(newPassword, salt);
        try (PreparedStatement p = c.prepareStatement("UPDATE users SET password_hash=?,password_salt=? WHERE id=? AND active=1")) {
            p.setString(1, hash);
            p.setString(2, salt);
            p.setInt(3, userId);
            if (p.executeUpdate() != 1) throw new SQLException("User not found or inactive");
        }
    }
}
