package medipharm.services;

import medipharm.database.UserDAO;
import medipharm.models.User;
import java.sql.SQLException;
import java.util.List;

/** User administration use cases. Authentication remains coordinated by the login flow. */
public final class UserService {
    private UserService() {}

    public static List<User> users() throws SQLException { return UserDAO.listUsers(); }
    public static void create(String username, char[] password, String role, String actor) throws SQLException {
        UserDAO.createUser(username, password, role, actor);
    }
    public static void setActive(int userId, boolean active, String actor) throws SQLException {
        UserDAO.setActive(userId, active, actor);
    }
    public static void resetPassword(int userId, char[] password, String actor) throws SQLException {
        UserDAO.resetPassword(userId, password, actor);
    }
}
