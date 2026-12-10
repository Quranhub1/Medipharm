package medipharm.database;

import medipharm.config.Database;
import medipharm.models.User;
import medipharm.security.PasswordHasher;
import medipharm.security.PasswordPolicy;
import medipharm.util.AppLogger;

import java.nio.file.Files;
import java.sql.*;
import java.time.Instant;
import java.util.*;

public final class UserDAO {
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final long LOCKOUT_MINUTES = 15;
    private static final String DUMMY_SALT = "AAAAAAAAAAAAAAAAAAAAAA==";
    private static final String DUMMY_HASH = PasswordHasher.hash(new char[0], DUMMY_SALT);
    private UserDAO() {}

    public static User authenticate(String username, char[] password) throws SQLException {
        String normalized = username == null ? "" : username.trim();
        String attemptKey = normalized.toLowerCase(Locale.ROOT);
        if (password == null) return null;

        try {
        try (Connection c = Database.getConnection()) {
            c.setAutoCommit(false);
            try {
                if (isLocked(c, attemptKey)) {
                    c.commit();
                    return null;
                }

                User user = null;
                String salt = DUMMY_SALT;
                String hash = DUMMY_HASH;
                try (PreparedStatement p = c.prepareStatement(
                        "SELECT id,username,role,active,password_hash,password_salt,must_change_password "
                                + "FROM users WHERE LOWER(username)=LOWER(?) AND active=1")) {
                    p.setString(1, normalized);
                    try (ResultSet r = p.executeQuery()) {
                        if (r.next()) {
                            salt = r.getString("password_salt");
                            hash = r.getString("password_hash");
                            user = new User(r.getInt("id"), r.getString("username"),
                                    r.getString("role"), r.getInt("active") == 1,
                                    r.getInt("must_change_password") == 1);
                        }
                    }
                }

                boolean valid = PasswordHasher.verify(password, salt, hash);
                if (!valid || user == null) {
                    recordFailure(c, attemptKey);
                    c.commit();
                    return null;
                }

                // Upgrade a legacy PBKDF2 hash (or an outdated Argon2id cost profile)
                // on successful authentication, inside the same transaction.
                if (PasswordHasher.needsRehash(hash)) {
                    String upgradedSalt = PasswordHasher.newSalt();
                    String upgradedHash = PasswordHasher.hash(password, upgradedSalt);
                    try (PreparedStatement p = c.prepareStatement(
                            "UPDATE users SET password_hash=?,password_salt=? WHERE id=?")) {
                        p.setString(1, upgradedHash);
                        p.setString(2, upgradedSalt);
                        p.setInt(3, user.id);
                        if (p.executeUpdate() != 1) {
                            throw new SQLException("Password hash upgrade could not be saved.");
                        }
                    }
                    audit(c, user.username, "PASSWORD_HASH_UPGRADED",
                            "Legacy or outdated password hash upgraded to Argon2id.");
                }

                try (PreparedStatement p = c.prepareStatement(
                        "DELETE FROM login_attempts WHERE username_key=?")) {
                    p.setString(1, attemptKey);
                    p.executeUpdate();
                }
                c.commit();

                // The bootstrap file is only for the generated initial administrator.
                // Remove it after that account has successfully authenticated.
                if ("admin".equalsIgnoreCase(user.username)) {
                    try {
                        Files.deleteIfExists(Database.getDataDirectory().resolve("INITIAL_ADMIN_CREDENTIALS.txt"));
                    } catch (Exception cleanupError) {
                        AppLogger.error("Remove first-login administrator credentials file", cleanupError);
                    }
                }
                return user;
            } catch (Exception e) {
                c.rollback();
                if (e instanceof SQLException se) throw se;
                if (e instanceof RuntimeException re) throw re;
                throw new SQLException("Authentication could not be completed.", e);
            }
        }
        } finally { Arrays.fill(password, '\0'); }
    }

    private static boolean isLocked(Connection c, String key) throws SQLException {
        String until;
        try (PreparedStatement p = c.prepareStatement(
                "SELECT locked_until FROM login_attempts WHERE username_key=?")) {
            p.setString(1, key);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) return false;
                until = r.getString(1);
            }
        }
        if (until == null || until.isBlank()) return false;
        boolean locked;
        try {
            locked = Instant.parse(until).isAfter(Instant.now());
        } catch (Exception invalidTimestamp) {
            locked = false;
        }
        if (locked) return true;
        try (PreparedStatement p = c.prepareStatement(
                "DELETE FROM login_attempts WHERE username_key=?")) {
            p.setString(1, key);
            p.executeUpdate();
        }
        return false;
    }

    private static void recordFailure(Connection c, String key) throws SQLException {
        // Keep the increment and threshold update in the caller's transaction.
        // Separating them avoids relying on SQLite's evaluation order for multiple
        // assignments in an UPSERT's DO UPDATE clause.
        String now = Instant.now().toString();
        String lockedUntil = Instant.now().plusSeconds(LOCKOUT_MINUTES * 60).toString();
        try (PreparedStatement increment = c.prepareStatement(
                "INSERT INTO login_attempts(username_key,failed_attempts,locked_until,last_attempt_at) "
                        + "VALUES(?,1,NULL,?) ON CONFLICT(username_key) DO UPDATE SET "
                        + "failed_attempts=failed_attempts+1,locked_until=NULL,last_attempt_at=excluded.last_attempt_at")) {
            increment.setString(1, key);
            increment.setString(2, now);
            increment.executeUpdate();
        }
        try (PreparedStatement applyLockout = c.prepareStatement(
                "UPDATE login_attempts SET locked_until=? WHERE username_key=? AND failed_attempts>=?")) {
            applyLockout.setString(1, lockedUntil);
            applyLockout.setString(2, key);
            applyLockout.setInt(3, MAX_FAILED_ATTEMPTS);
            applyLockout.executeUpdate();
        }
    }


    /** Returns the remaining lockout time for the supplied username, or zero when it is not locked. */
    public static long getLockoutRemainingSeconds(String username) throws SQLException {
        String key = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(
                     "SELECT locked_until FROM login_attempts WHERE username_key=?")) {
            p.setString(1, key);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) return 0L;
                String lockedUntil = r.getString(1);
                if (lockedUntil == null || lockedUntil.isBlank()) return 0L;
                try {
                    long remaining = java.time.Duration.between(Instant.now(), Instant.parse(lockedUntil)).getSeconds();
                    return remaining < 0 ? 0L : remaining + 1L;
                } catch (RuntimeException invalidTimestamp) {
                    return 0L;
                }
            }
        }
    }

    public static List<User> listUsers() throws SQLException {
        List<User> out = new ArrayList<>();
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(
                     "SELECT id,username,role,active,must_change_password FROM users ORDER BY username");
             ResultSet r = p.executeQuery()) {
            while (r.next()) out.add(new User(r.getInt(1), r.getString(2), r.getString(3),
                    r.getInt(4) == 1, r.getInt(5) == 1));
        }
        return out;
    }

    public static void createUser(String username, char[] password, String role, String actor) throws SQLException {
        try {
        if (username == null || !username.matches("[A-Za-z0-9._-]{3,40}"))
            throw new IllegalArgumentException("Username must be 3–40 characters (letters, numbers, dot, underscore or hyphen).");
        PasswordPolicy.validate(password);
        if (!Set.of("ADMIN", "PHARMACIST", "CASHIER").contains(role))
            throw new IllegalArgumentException("Select a valid role.");
        String salt = PasswordHasher.newSalt(), hash = PasswordHasher.hash(password, salt);
        try (Connection c = Database.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement p = c.prepareStatement(
                        "INSERT INTO users(username,password_hash,password_salt,role,active,must_change_password) VALUES(?,?,?,?,1,1)")) {
                    p.setString(1, username.trim()); p.setString(2, hash); p.setString(3, salt); p.setString(4, role);
                    p.executeUpdate();
                }
                audit(c, actor, "USER_CREATED", "username=" + username + "; role=" + role);
                c.commit();
            } catch (Exception e) {
                c.rollback();
                if (e instanceof SQLException se) throw se;
                if (e instanceof RuntimeException re) throw re;
                throw new SQLException("User creation failed.", e);
            }
        }
        } finally { if (password != null) Arrays.fill(password, '\0'); }
    }

    public static void setActive(int userId, boolean active, String actor) throws SQLException {
        try (Connection c = Database.getConnection()) {
            c.setAutoCommit(false);
            try {
                String role; int current;
                try (PreparedStatement p = c.prepareStatement("SELECT role,active FROM users WHERE id=?")) {
                    p.setInt(1, userId);
                    try (ResultSet r = p.executeQuery()) {
                        if (!r.next()) throw new SQLException("User not found.");
                        role = r.getString(1); current = r.getInt(2);
                    }
                }
                if (current == (active ? 1 : 0)) { c.commit(); return; }
                if (!active && "ADMIN".equalsIgnoreCase(role)) {
                    try (PreparedStatement p = c.prepareStatement(
                            "SELECT COUNT(*) FROM users WHERE role='ADMIN' AND active=1");
                         ResultSet r = p.executeQuery()) {
                        if (r.next() && r.getInt(1) <= 1)
                            throw new IllegalArgumentException("The last active administrator cannot be deactivated.");
                    }
                }
                try (PreparedStatement p = c.prepareStatement("UPDATE users SET active=? WHERE id=?")) {
                    p.setInt(1, active ? 1 : 0); p.setInt(2, userId); p.executeUpdate();
                }
                audit(c, actor, active ? "USER_ACTIVATED" : "USER_DEACTIVATED", "user_id=" + userId);
                c.commit();
            } catch (Exception e) {
                c.rollback();
                if (e instanceof SQLException se) throw se;
                if (e instanceof RuntimeException re) throw re;
                throw new SQLException("User status update failed.", e);
            }
        }
    }

    public static void resetPassword(int userId, char[] newPassword, String actor) throws SQLException {
        try {
        PasswordPolicy.validate(newPassword);
        String newSalt = PasswordHasher.newSalt(), newHash = PasswordHasher.hash(newPassword, newSalt);
        try (Connection c = Database.getConnection()) {
            c.setAutoCommit(false);
            try {
                archiveCurrentPassword(c, userId);
                try (PreparedStatement p = c.prepareStatement(
                        "UPDATE users SET password_hash=?,password_salt=?,must_change_password=1 WHERE id=?")) {
                    p.setString(1, newHash); p.setString(2, newSalt); p.setInt(3, userId);
                    if (p.executeUpdate() != 1) throw new SQLException("User not found.");
                }
                audit(c, actor, "USER_PASSWORD_RESET", "user_id=" + userId);
                c.commit();
            } catch (Exception e) {
                c.rollback();
                if (e instanceof SQLException se) throw se;
                if (e instanceof RuntimeException re) throw re;
                throw new SQLException("Password reset failed.", e);
            }
        }
        } finally { if (newPassword != null) Arrays.fill(newPassword, '\0'); }
    }

    public static void changePassword(int userId, char[] currentPassword, char[] newPassword) throws SQLException {
        try {
        if (currentPassword == null || currentPassword.length == 0)
            throw new IllegalArgumentException("Enter your current password.");
        PasswordPolicy.validate(newPassword);

        try (Connection c = Database.getConnection()) {
            c.setAutoCommit(false);
            try {
                String username, salt, hash;
                try (PreparedStatement p = c.prepareStatement(
                        "SELECT username,password_hash,password_salt FROM users WHERE id=? AND active=1")) {
                    p.setInt(1, userId);
                    try (ResultSet r = p.executeQuery()) {
                        if (!r.next()) throw new IllegalArgumentException("The account is unavailable.");
                        username = r.getString(1); hash = r.getString(2); salt = r.getString(3);
                    }
                }
                if (!PasswordHasher.verify(currentPassword, salt, hash))
                    throw new IllegalArgumentException("The current password is incorrect.");
                if (PasswordHasher.verify(newPassword, salt, hash))
                    throw new IllegalArgumentException("Choose a password you have not used recently.");

                try (PreparedStatement p = c.prepareStatement(
                        "SELECT password_hash,password_salt FROM password_history WHERE user_id=? "
                                + "ORDER BY created_at DESC,id DESC LIMIT 5")) {
                    p.setInt(1, userId);
                    try (ResultSet r = p.executeQuery()) {
                        while (r.next()) {
                            if (PasswordHasher.verify(newPassword, r.getString(2), r.getString(1)))
                                throw new IllegalArgumentException("Choose a password you have not used recently.");
                        }
                    }
                }

                archiveCurrentPassword(c, userId);
                String newSalt = PasswordHasher.newSalt();
                try (PreparedStatement p = c.prepareStatement(
                        "UPDATE users SET password_hash=?,password_salt=?,must_change_password=0 WHERE id=? AND active=1")) {
                    p.setString(1, PasswordHasher.hash(newPassword, newSalt));
                    p.setString(2, newSalt); p.setInt(3, userId);
                    if (p.executeUpdate() != 1) throw new SQLException("Password update failed.");
                }
                trimPasswordHistory(c, userId);
                audit(c, username, "PASSWORD_CHANGED", "User changed their own password.");
                c.commit();
            } catch (Exception e) {
                c.rollback();
                if (e instanceof SQLException se) throw se;
                if (e instanceof IllegalArgumentException ia) throw ia;
                throw new SQLException("Password change failed.", e);
            }
        }
        } finally {
            if (currentPassword != null) Arrays.fill(currentPassword, '\0');
            if (newPassword != null) Arrays.fill(newPassword, '\0');
        }
    }

    private static void archiveCurrentPassword(Connection c, int userId) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO password_history(user_id,password_hash,password_salt) "
                        + "SELECT id,password_hash,password_salt FROM users WHERE id=? AND password_hash IS NOT NULL")) {
            p.setInt(1, userId); p.executeUpdate();
        }
        trimPasswordHistory(c, userId);
    }

    private static void trimPasswordHistory(Connection c, int userId) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "DELETE FROM password_history WHERE user_id=? AND id NOT IN "
                        + "(SELECT id FROM password_history WHERE user_id=? ORDER BY created_at DESC,id DESC LIMIT 5)")) {
            p.setInt(1, userId); p.setInt(2, userId); p.executeUpdate();
        }
    }

    private static void audit(Connection c, String user, String action, String details) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")) {
            p.setString(1, user); p.setString(2, action); p.setString(3, details); p.executeUpdate();
        }
    }
}