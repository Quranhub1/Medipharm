package medipharm.security;

import medipharm.config.Database;
import medipharm.database.UserDAO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

class LoginLockoutTest {
    @TempDir
    static Path dataDirectory;

    @BeforeAll
    static void initializeIsolatedDatabase() throws SQLException {
        System.setProperty("medipharm.dataDir", dataDirectory.toString());
        Database.initialize();
    }

    @Test
    void locksAfterFiveFailuresAndReportsRemainingDuration() throws SQLException {
        String username = "lockout-integration-test";

        for (int attempt = 0; attempt < 5; attempt++) {
            char[] password = "incorrect-password".toCharArray();
            assertNull(UserDAO.authenticate(username, password));
            assertArrayEquals(new char[password.length], password,
                    "Authentication must clear the caller-provided password array.");
        }

        long remaining = UserDAO.getLockoutRemainingSeconds(username);
        assertTrue(remaining > 0 && remaining <= 15 * 60,
                "The fifth failed attempt must start a 15-minute lockout.");

        char[] blockedPassword = "another-password".toCharArray();
        assertNull(UserDAO.authenticate(username, blockedPassword),
                "Authentication must remain blocked while the lockout is active.");
        assertArrayEquals(new char[blockedPassword.length], blockedPassword);
        assertTrue(UserDAO.getLockoutRemainingSeconds(username) > 0);
    }
}
