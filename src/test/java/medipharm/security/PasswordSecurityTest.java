package medipharm.security;

import medipharm.config.Database;
import medipharm.security.DatabaseKeyStore;
import com.bloomberg.selekt.jdbc.driver.SelektDataSource;
import medipharm.database.UserDAO;
import medipharm.database.PatientDAO;
import medipharm.database.MedicineDAO;
import medipharm.models.Medicine;
import medipharm.models.Patient;
import medipharm.services.TransactionManager;
import medipharm.models.User;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class PasswordSecurityTest {
    private static String previousHome;
    private static String previousDataDirectory;
    private static String previousTestMode;
    private static Path testHome;

    @BeforeAll
    static void initializeIsolatedDatabase() throws Exception {
        previousHome = System.getProperty("user.home");
        previousDataDirectory = System.getProperty("medipharm.dataDir");
        previousTestMode = System.getProperty("medipharm.testMode");
        testHome = Files.createTempDirectory("medipharm-security-test-");
        System.setProperty("user.home", testHome.toString());
        System.setProperty("medipharm.dataDir", testHome.resolve(".medipharm").toString());
        System.setProperty("medipharm.testMode", "true");

        // Seed a genuine plaintext SQLite file to exercise first-start encryption migration.
        Path legacyDatabase = testHome.resolve(".medipharm").resolve("Medipharm.db");
        Files.createDirectories(legacyDatabase.getParent());
        SelektNativeLibraryLoader.prepare();
        SelektDataSource legacy = new SelektDataSource();
        legacy.setDatabasePath(legacyDatabase.toString());
        try {
            try (Connection connection = legacy.getConnection();
                 Statement statement = connection.createStatement()) {
                statement.executeUpdate("CREATE TABLE migration_probe(id INTEGER PRIMARY KEY, value TEXT NOT NULL)");
                statement.executeUpdate("INSERT INTO migration_probe(value) VALUES ('legacy-record')");
            }
        } finally {
            legacy.close();
        }
        Database.initialize();
    }

    @AfterAll
    static void restoreHome() throws Exception {
        Database.shutdown();
        if (previousHome != null) System.setProperty("user.home", previousHome);
        if (previousDataDirectory == null) System.clearProperty("medipharm.dataDir");
        else System.setProperty("medipharm.dataDir", previousDataDirectory);
        if (previousTestMode == null) System.clearProperty("medipharm.testMode");
        else System.setProperty("medipharm.testMode", previousTestMode);
        if (testHome != null) {
            try (var paths = Files.walk(testHome)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
    }

    @Test
    void startupMigratesLegacyPlaintextDatabaseToSqlCipher() throws Exception {
        Path database = testHome.resolve(".medipharm").resolve("Medipharm.db");
        assertFalse(DatabaseKeyStore.isPlaintextDatabase(database),
                "The live database must no longer have the standard plaintext SQLite header.");
        try (Connection connection = Database.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT value FROM migration_probe WHERE id=1")) {
            assertTrue(result.next());
            assertEquals("legacy-record", result.getString(1));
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
        Arrays.fill(password, (char) 0);
        assertArrayEquals(new char[password.length], password);
    }

    @Test
    void argon2idHashUsesCurrentParametersAndRejectsWrongPassword() {
        char[] password = "StrongPass1!".toCharArray();
        String salt = PasswordHasher.newSalt();
        String hash = PasswordHasher.hash(password, salt);

        assertTrue(hash.startsWith("$argon2id$v=19$m=65536,t=3,p=1$"));
        assertTrue(PasswordHasher.verify(password, salt, hash));
        assertFalse(PasswordHasher.verify("WrongPass1!".toCharArray(), salt, hash));
        assertFalse(PasswordHasher.needsRehash(hash));
        assertTrue(PasswordHasher.needsRehash("legacy-pbkdf2-hash"));
        assertFalse(PasswordHasher.verify(password, salt,
                "$argon2id$v=19$m=999999999,t=3,p=1$AAAAAAAAAAAAAAAAAAAAAA$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"));
        Arrays.fill(password, (char) 0);
    }

    @Test
    void legacyPbkdf2HashesRemainVerifiableAndAreUpgradedAtLogin() throws Exception {
        UserDAO.createUser("legacy_user", "LegacyPass1!".toCharArray(), "CASHIER", "test");
        String oldSalt = PasswordHasher.newSalt();
        String oldHash = legacyPbkdf2Hash("LegacyPass1!".toCharArray(), oldSalt);

        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(
                     "UPDATE users SET password_hash=?,password_salt=? WHERE username=?")) {
            p.setString(1, oldHash);
            p.setString(2, oldSalt);
            p.setString(3, "legacy_user");
            assertEquals(1, p.executeUpdate());
        }

        assertTrue(PasswordHasher.verify("LegacyPass1!".toCharArray(), oldSalt, oldHash));
        User authenticated = UserDAO.authenticate("legacy_user", "LegacyPass1!".toCharArray());
        assertNotNull(authenticated);

        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(
                     "SELECT password_hash,password_salt FROM users WHERE username=?")) {
            p.setString(1, "legacy_user");
            try (var result = p.executeQuery()) {
                assertTrue(result.next());
                String upgradedHash = result.getString(1);
                String upgradedSalt = result.getString(2);
                assertTrue(upgradedHash.startsWith("$argon2id$v=19$m=65536,t=3,p=1$"));
                assertNotEquals(oldSalt, upgradedSalt);
                assertTrue(PasswordHasher.verify("LegacyPass1!".toCharArray(), upgradedSalt, upgradedHash));
                assertFalse(PasswordHasher.needsRehash(upgradedHash));
            }
        }
    }

    private static String legacyPbkdf2Hash(char[] password, String salt) throws Exception {
        javax.crypto.spec.PBEKeySpec spec = new javax.crypto.spec.PBEKeySpec(
                password, java.util.Base64.getDecoder().decode(salt), 210_000, 256);
        byte[] derived = null;
        try {
            derived = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
            return java.util.Base64.getEncoder().encodeToString(derived);
        } finally {
            spec.clearPassword();
            if (derived != null) Arrays.fill(derived, (byte) 0);
            Arrays.fill(password, (char) 0);
        }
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
    void moneyTablesExposeOnlyIntegerMinorUnitColumns() throws Exception {
        String[][] forbidden = {
                {"medicines","price"}, {"medicines","cost_price"},
                {"dispensing","unit_price"}, {"dispensing","total"}, {"dispensing","unit_cost"},
                {"purchases","unit_cost"},
                {"sales","subtotal"}, {"sales","discount"}, {"sales","total"},
                {"sales","amount_paid"}, {"sales","change_due"},
                {"sale_items","unit_price"}, {"sale_items","line_total"}, {"sale_items","unit_cost"},
                {"sale_payments","amount"}
        };
        try (Connection connection = Database.getConnection(); Statement statement = connection.createStatement()) {
            for (String[] column : forbidden) {
                boolean found = false;
                try (ResultSet rows = statement.executeQuery("PRAGMA table_info(" + column[0] + ")")) {
                    while (rows.next()) if (column[1].equalsIgnoreCase(rows.getString("name"))) found = true;
                }
                assertFalse(found, "Legacy REAL money column remains: " + column[0] + "." + column[1]);
            }
        }
    }

    @Test
    void medicinePricesPersistAsIntegerMinorUnits() throws Exception {
        Medicine medicine = new Medicine(0, "Cents Test Medicine", "10 mg", 12.34, 25,
                null, "CENTS-BATCH", java.time.LocalDate.now().plusYears(1).toString(),
                null, null, "Other / unclassified", 7.89, "Tablet");
        MedicineDAO.add(medicine, 5);
        Medicine saved = MedicineDAO.searchMedicine("Cents Test Medicine").get(0);
        assertEquals(1_234L, saved.getPriceCents());
        assertEquals(789L, saved.getCostPriceCents());
        assertEquals(12.34, saved.getPrice());
        assertEquals(7.89, saved.getCostPrice());
    }

    @Test
    void databaseBackupAndRestorePreservesTheSelectedSnapshot() throws Exception {
        PatientDAO.add(new Patient(0L, "BACKUP-BEFORE", "Backup Snapshot Patient", null, null, null, null, null));
        Path backup = testHome.resolve("medipharm-test-backup.db");
        Database.backupTo(backup);
        assertFalse(DatabaseKeyStore.isPlaintextDatabase(backup),
                "MEDIPHARM backups must be encrypted, not ordinary SQLite files.");
        PatientDAO.add(new Patient(0L, "BACKUP-AFTER", "Post Backup Patient", null, null, null, null, null));

        Path safetyCopy = Database.restoreFrom(backup);
        assertTrue(Files.isRegularFile(safetyCopy));
        assertEquals(1, PatientDAO.search("Backup Snapshot Patient").size());
        assertEquals(0, PatientDAO.search("Post Backup Patient").size());
    }

    @Test
    void patientRegistryHasNoConfiguredRecordLimitAndUsesPagedReads() throws Exception {
        final int records = 1_050;
        TransactionManager.run(connection -> {
            for (int i = 0; i < records; i++) {
                PatientDAO.add(connection, new Patient(0L, "LOAD-" + i,
                        "Uncapped Patient " + i, null, null, null, null, null));
            }
            return null;
        });

        assertTrue(PatientDAO.count() >= records);
        assertEquals(100, PatientDAO.searchPage("Uncapped Patient", 100, 0).size());
        assertEquals(100, PatientDAO.searchPage("Uncapped Patient", 100, 100).size());
        assertEquals(50, PatientDAO.searchPage("Uncapped Patient", 100, 1_000).size());
        assertEquals(1_050L, PatientDAO.countMatching("Uncapped Patient"));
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
