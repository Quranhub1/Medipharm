package medipharm.database;

import medipharm.config.Database;
import medipharm.models.User;
import medipharm.security.PasswordHasher;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public final class UserDAO {
    private UserDAO() {}

    public static User authenticate(String username, String password) throws SQLException {
        String sql = """
                SELECT id, username, role, active, password_hash, password_salt, must_change_password
                FROM users
                WHERE username = ? AND active = 1
                """;

        try (Connection connection = Database.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, username == null ? "" : username.trim());

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return null;
                }

                if (!PasswordHasher.verify(password, result.getString("password_salt"),
                        result.getString("password_hash"))) {
                    return null;
                }

                return new User(
                        result.getInt("id"),
                        result.getString("username"),
                        result.getString("role"),
                        result.getInt("active") == 1,
                        result.getInt("must_change_password") == 1
                );
            }
        }
    }

    public static void changePassword(int userId, String currentPassword, String newPassword)
            throws SQLException {
        if (currentPassword == null || currentPassword.isEmpty()) {
            throw new IllegalArgumentException("Enter your current password.");
        }
        if (newPassword == null || newPassword.length() < 10) {
            throw new IllegalArgumentException("The new password must contain at least 10 characters.");
        }
        if (newPassword.equals(currentPassword)) {
            throw new IllegalArgumentException("Choose a password different from your current password.");
        }

        try (Connection connection = Database.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String username;
                String salt;
                String hash;

                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT username, password_hash, password_salt FROM users WHERE id = ? AND active = 1")) {
                    statement.setInt(1, userId);
                    try (ResultSet result = statement.executeQuery()) {
                        if (!result.next()) {
                            throw new SQLException("The account was not found or is inactive.");
                        }
                        username = result.getString("username");
                        salt = result.getString("password_salt");
                        hash = result.getString("password_hash");
                    }
                }

                if (!PasswordHasher.verify(currentPassword, salt, hash)) {
                    throw new IllegalArgumentException("The current password is incorrect.");
                }

                String newSalt = PasswordHasher.newSalt();
                String newHash = PasswordHasher.hash(newPassword, newSalt);

                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE users SET password = '[managed]', password_hash = ?, password_salt = ?, " +
                                "must_change_password = 0 WHERE id = ? AND active = 1")) {
                    statement.setString(1, newHash);
                    statement.setString(2, newSalt);
                    statement.setInt(3, userId);
                    if (statement.executeUpdate() != 1) {
                        throw new SQLException("The password could not be updated.");
                    }
                }

                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO audit_log(username, action, details) VALUES(?, ?, ?)")) {
                    statement.setString(1, username);
                    statement.setString(2, "PASSWORD_CHANGED");
                    statement.setString(3, "User changed their own password.");
                    statement.executeUpdate();
                }

                connection.commit();
            } catch (Exception exception) {
                connection.rollback();
                if (exception instanceof SQLException sqlException) {
                    throw sqlException;
                }
                if (exception instanceof IllegalArgumentException illegalArgumentException) {
                    throw illegalArgumentException;
                }
                throw new SQLException("Password change failed.", exception);
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }
}
