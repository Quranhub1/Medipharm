package medipharm.security;

import medipharm.config.Database;
import medipharm.database.UserDAO;
import medipharm.models.User;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class PasswordSecurityTest {
    private static String previousHome;
    private static Path testHome;

    @BeforeAll
    static void initializeIsolatedDatabase() throws Exception {
        previousHome = System.getProperty("user.home");
        testHome = Files.createTempDirectory("medipharm-security-test-");
        System.setProperty("user.home", testHome.toString());
        Database.initialize();
    }

    @AfterAll
    static void restoreHome() throws Exception {
        if (previousHome != null) System.setProperty("user.home", previousHome);
        if (testHome != null) {
            try (var paths = Files.walk(testHome)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
    }

    @Test
    void passwordPolicyRequiresLengthUppercaseDigitAndSymbol() {
        assertDoesNotThrow(() -> PasswordPolicy.validate("StrongPass1!".toCharArray()));
        assertThrows(IllegalArgumentException.class,
                () -> PasswordPolicy.validate("short1!".toCharArray()));
        assertThrows(IllegalArgumentException.class,
                () -> PasswordPolicy.validate("lowercasepass1!".toCharArray()));
        assertThrows(IllegalArgumentException.class,
                () -> PasswordPolicy.validate("NoDigitsHere!!".toCharArray()));
        assertThrows(IllegalArgumentException.class,
                () -> PasswordPolicy.validate("NoSymbol12345".toCharArray()));
    }

    @Test
    void passwordHashVerifiesWithoutRetainingPlaintext() {
        char[] password = "StrongPass1!".toCharArray();
        String salt = PasswordHasher.newSalt();
        String hash = PasswordHasher.hash(password, salt);
        assertTrue(PasswordHasher.verify(password, salt, hash));
        assertFalse(PasswordHasher.verify("WrongPass1!".toCharArray(), salt, hash));
        Arrays.fill(password, '\0');
        assertArrayEquals(new char[password.length], password);
    }

    @Test
    void bootstrapCredentialIsDeletedAfterAdministratorAuthenticates() throws Exception {
        Path credentials = Database.getDataDirectory().resolve("INITIAL_ADMIN_CREDENTIALS.txt");
        assertTrue(Files.exists(credentials));
        String contents = Files.readString(credentials);
        String marker = "Temporary password: ";
        int start = contents.indexOf(marker) + marker.length();
        int end = contents.indexOf('\n', start);
        char[] temporaryPassword = contents.substring(start, end).toCharArray();
        try {
            User admin = UserDAO.authenticate("admin", temporaryPassword);
            assertNotNull(admin);
            assertTrue(admin.mustChangePassword);
            assertFalse(Files.exists(credentials));
        } finally {
            Arrays.fill(temporaryPassword, '\0');
        }
    }

    @Test
    void fiveFailedAttemptsLockTheUsernameUntilTheCooldownExpires() throws Exception {
        UserDAO.createUser("rate_limited", "StrongPass1!".toCharArray(), "CASHIER", "test");
        for (int i = 0; i < 5; i++) {
            assertNull(UserDAO.authenticate("rate_limited", "WrongPass1!".toCharArray()));
        }
        assertNull(UserDAO.authenticate("rate_limited", "StrongPass1!".toCharArray()));

        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(
                     "UPDATE login_attempts SET locked_until=? WHERE username_key=?")) {
            p.setString(1, Instant.now().minusSeconds(1).toString());
            p.setString(2, "rate_limited");
            p.executeUpdate();
        }
        assertNotNull(UserDAO.authenticate("rate_limited", "StrongPass1!".toCharArray()));
    }

    @Test
    void previousPasswordCannotBeReused() throws Exception {
        UserDAO.createUser("history_user", "FirstPass1!".toCharArray(), "CASHIER", "test");
        User user = UserDAO.authenticate("history_user", "FirstPass1!".toCharArray());
        assertNotNull(user);

        UserDAO.changePassword(user.id, "FirstPass1!".toCharArray(), "SecondPass2@".toCharArray());
        assertThrows(IllegalArgumentException.class,
                () -> UserDAO.changePassword(user.id, "SecondPass2@".toCharArray(), "FirstPass1!".toCharArray()));
    }
}
