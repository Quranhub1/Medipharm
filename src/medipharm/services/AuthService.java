package medipharm.services;

import medipharm.database.UserDAO;
import medipharm.models.User;
import java.sql.SQLException;

/** Authentication and credential-change use cases. */
public final class AuthService {
    private AuthService() {}

    public static User authenticate(String username, char[] password) throws SQLException {
        return UserDAO.authenticate(username, password);
    }

    public static long getLockoutRemainingSeconds(String username) throws SQLException {
        return UserDAO.getLockoutRemainingSeconds(username);
    }

    public static void changePassword(long userId, char[] currentPassword, char[] newPassword) throws SQLException {
        if (userId <= 0) throw new IllegalArgumentException("A valid signed-in user is required.");
        UserDAO.changePassword(Math.toIntExact(userId), currentPassword, newPassword);
    }
}
