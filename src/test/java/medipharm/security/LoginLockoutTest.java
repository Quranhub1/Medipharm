package medipharm.security;

import medipharm.config.Database;
import medipharm.database.UserDAO;
import medipharm.database.MedicineDAO;
import medipharm.models.Medicine;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

class LoginLockoutTest {
    @TempDir
    static Path dataDirectory;
    private static String previousDataDirectory;
    private static String previousTestMode;

    @BeforeAll
    static void initializeIsolatedDatabase() throws SQLException {
        previousDataDirectory = System.getProperty("medipharm.dataDir");
        previousTestMode = System.getProperty("medipharm.testMode");
        System.setProperty("medipharm.dataDir", dataDirectory.toString());
        System.setProperty("medipharm.testMode", "true");
        Database.initialize();
    }

    @AfterAll
    static void closeDatabase() throws SQLException {
        Database.shutdown();
        if (previousDataDirectory == null) System.clearProperty("medipharm.dataDir");
        else System.setProperty("medipharm.dataDir", previousDataDirectory);
        if (previousTestMode == null) System.clearProperty("medipharm.testMode");
        else System.setProperty("medipharm.testMode", previousTestMode);
    }

    @Test
    void locksAfterFiveFailuresAndReportsRemainingDuration() throws SQLException {
        String username = "lockout-integration-test";
        // Use a real active account so this exercises the same password-verification
        // branch as a genuine user entering an incorrect password.
        UserDAO.createUser(username, "Correct-Password-123!".toCharArray(), "CASHIER", "test");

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
    @Test
    void inventoryPaginationReturnsStablePagesAndFilteredCounts() throws SQLException {
        String searchTerm = "Pagination Integration Medicine";
        String expiry = LocalDate.now().plusYears(1).toString();
        for (int i = 0; i < 3; i++) {
            MedicineDAO.add(new Medicine(0, searchTerm + " " + i, "10 mg", 2.50, 5,
                    null, "PAGE-" + i, expiry, null, null, "Analgesics", 1.00, "Tablet"));
        }

        assertEquals(3L, MedicineDAO.countMedicines(searchTerm));
        assertEquals(2, MedicineDAO.searchMedicinePage(searchTerm, 0, 2).size());
        assertEquals(1, MedicineDAO.searchMedicinePage(searchTerm, 1, 2).size());
        assertThrows(IllegalArgumentException.class,
                () -> MedicineDAO.getMedicinesPage(0, 0));
    }

}
