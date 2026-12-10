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
                statement.executeUpdate("CREATE TABLE medicines(id INTEGER PRIMARY KEY,name TEXT NOT NULL,strength TEXT,price REAL NOT NULL DEFAULT 0 CHECK(price>=0),stock INTEGER NOT NULL DEFAULT 0,voucher TEXT,batch TEXT,expiry TEXT,entry_date TEXT DEFAULT CURRENT_DATE,low_stock_level INTEGER DEFAULT 10,cost_price REAL DEFAULT 0)");
                statement.executeUpdate("CREATE TABLE dispensing(id INTEGER PRIMARY KEY,medicine_id INTEGER,patient_id INTEGER,quantity INTEGER,unit_price REAL NOT NULL,total REAL NOT NULL,dispensed_by TEXT,diagnosis TEXT,prescription_ref TEXT,dispensed_at TEXT DEFAULT CURRENT_TIMESTAMP,unit_cost REAL)");
                statement.executeUpdate("CREATE TABLE purchases(id INTEGER PRIMARY KEY,supplier_id INTEGER,invoice_number TEXT,medicine_id INTEGER,quantity INTEGER,unit_cost REAL NOT NULL CHECK(unit_cost>=0),purchased_at TEXT DEFAULT CURRENT_TIMESTAMP,received_by TEXT)");
                statement.executeUpdate("CREATE TABLE sales(id INTEGER PRIMARY KEY,receipt_no TEXT,cashier_user_id INTEGER,cashier_username TEXT,subtotal REAL,discount REAL,total REAL,amount_paid REAL,change_due REAL,payment_method TEXT,status TEXT,created_at TEXT DEFAULT CURRENT_TIMESTAMP)");
                statement.executeUpdate("CREATE TABLE sale_items(id INTEGER PRIMARY KEY,sale_id INTEGER,medicine_id INTEGER,medicine_name TEXT,strength TEXT,batch TEXT,quantity INTEGER,unit_price REAL,line_total REAL,unit_cost REAL)");
                statement.executeUpdate("CREATE TABLE sale_payments(id INTEGER PRIMARY KEY,sale_id INTEGER,payment_method TEXT,amount REAL,reference TEXT,paid_at TEXT DEFAULT CURRENT_TIMESTAMP)");
                statement.executeUpdate("INSERT INTO medicines(id,name,price,stock,cost_price) VALUES(1,'Legacy Medicine',12.34,20,7.89)");
                statement.executeUpdate("INSERT INTO dispensing(id,medicine_id,quantity,unit_price,total,unit_cost) VALUES(1,1,2,12.34,24.68,7.89)");
                statement.executeUpdate("INSERT INTO purchases(id,medicine_id,quantity,unit_cost) VALUES(1,1,3,7.89)");
                statement.executeUpdate("INSERT INTO sales(id,receipt_no,cashier_username,subtotal,discount,total,amount_paid,change_due,payment_method,status) VALUES(1,'LEGACY-1','legacy',24.68,1,23.68,25,1.32,'CASH','COMPLETED')");
                statement.executeUpdate("INSERT INTO sale_items(id,sale_id,medicine_id,medicine_name,quantity,unit_price,line_total,unit_cost) VALUES(1,1,1,'Legacy Medicine',2,12.34,24.68,7.89)");
                statement.executeUpdate("INSERT INTO sale_payments(id,sale_id,payment_method,amount) VALUES(1,1,'CASH',23.68)");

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
    void schemaVersionIsRecordedAfterSuccessfulInitialization() throws Exception {
        try (Connection connection = Database.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT version,COUNT(*) OVER() AS version_count FROM schema_version ORDER BY version DESC LIMIT 1")) {
            assertTrue(result.next(), "A successful initialization must record its schema version.");
            assertEquals(2, result.getInt("version"), "All registered sequential migrations must be applied.");
            assertEquals(2, result.getInt("version_count"), "A fresh database must record versions 1 and 2 exactly once.");
        }
        Database.initialize();
        try (Connection connection = Database.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM schema_version")) {
            assertTrue(result.next());
            assertEquals(2, result.getInt(1), "Repeated initialization must not duplicate schema versions.");
        }
    }

    @Test
    void sequentialSchemaMigrationUpgradesVersionOneAndIsIdempotent() throws Exception {
        // Recreate a genuine v1 state by removing only the indexes introduced by v2.
        try (Connection connection = Database.getConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP INDEX IF EXISTS idx_sale_items_uncosted");
            statement.executeUpdate("DROP INDEX IF EXISTS idx_dispensing_uncosted");
            statement.executeUpdate("DROP INDEX IF EXISTS idx_purchases_medicine_date");
            assertEquals(1, statement.executeUpdate(
                    "DELETE FROM schema_version WHERE version=2"));
        }

        Database.initialize();

        try (Connection connection = Database.getConnection();
             PreparedStatement query = connection.prepareStatement(
                     "SELECT name FROM sqlite_master WHERE type='index' AND name IN "
                             + "('idx_sale_items_uncosted','idx_dispensing_uncosted','idx_purchases_medicine_date')")) {
            try (ResultSet result = query.executeQuery()) {
                java.util.Set<String> names = new java.util.HashSet<>();
                while (result.next()) names.add(result.getString(1));
                assertEquals(java.util.Set.of("idx_sale_items_uncosted", "idx_dispensing_uncosted",
                        "idx_purchases_medicine_date"), names);
            }
        }

        Database.initialize();
        try (Connection connection = Database.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT version FROM schema_version ORDER BY version")) {
            assertTrue(result.next());
            assertEquals(1, result.getInt(1));
            assertTrue(result.next());
            assertEquals(2, result.getInt(1));
            assertFalse(result.next(), "Each migration version must be recorded exactly once.");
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
    void startupMigratesLegacyMoneyValuesToCentsBeforeDroppingRealColumns() throws Exception {
        try (Connection connection = Database.getConnection(); Statement statement = connection.createStatement()) {
            assertEquals(1_234L, scalar(statement, "SELECT price_cents FROM medicines WHERE id=1"));
            assertEquals(789L, scalar(statement, "SELECT cost_price_cents FROM medicines WHERE id=1"));
            assertEquals(2_468L, scalar(statement, "SELECT total_cents FROM dispensing WHERE id=1"));
            assertEquals(789L, scalar(statement, "SELECT unit_cost_cents FROM purchases WHERE id=1"));
            assertEquals(2_468L, scalar(statement, "SELECT subtotal_cents FROM sales WHERE id=1"));
            assertEquals(100L, scalar(statement, "SELECT discount_cents FROM sales WHERE id=1"));
            assertEquals(2_368L, scalar(statement, "SELECT total_cents FROM sales WHERE id=1"));
            assertEquals(2_500L, scalar(statement, "SELECT amount_paid_cents FROM sales WHERE id=1"));
            assertEquals(132L, scalar(statement, "SELECT change_due_cents FROM sales WHERE id=1"));
            assertEquals(1_234L, scalar(statement, "SELECT unit_price_cents FROM sale_items WHERE id=1"));
            assertEquals(2_468L, scalar(statement, "SELECT line_total_cents FROM sale_items WHERE id=1"));
            assertEquals(789L, scalar(statement, "SELECT unit_cost_cents FROM sale_items WHERE id=1"));
            assertEquals(2_368L, scalar(statement, "SELECT amount_cents FROM sale_payments WHERE id=1"));
        }
    }

    private static long scalar(Statement statement, String sql) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertTrue(result.next());
            return result.getLong(1);
        }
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
    void serviceViewModelsExposeReadOnlyProjectionsWithoutClinicalFreeText() throws Exception {
        PatientDAO.add(new Patient(0L, "VIEW-PATIENT-1", "View Model Patient",
                "0700000000", 30, "OTHER", "private allergy details", "private clinical notes"));
        var patientView = medipharm.services.PatientService.patientViews().stream()
                .filter(patient -> "VIEW-PATIENT-1".equals(patient.patientNumber()))
                .findFirst().orElseThrow();
        assertEquals("View Model Patient", patientView.fullName());
        assertEquals(30, patientView.age());
        assertFalse(patientView.toString().contains("private clinical notes"));
        assertFalse(patientView.toString().contains("private allergy details"));

        Medicine medicine = new Medicine(0, "View Model Medicine", "5 mg", 4.25, 3,
                null, "VIEW-BATCH", java.time.LocalDate.now().plusYears(1).toString(),
                null, "VIEW-BARCODE", "Analgesics", 2.10, "Tablet");
        MedicineDAO.add(medicine, 5);
        var medicineView = medipharm.services.InventoryService.medicineViews().stream()
                .filter(item -> "View Model Medicine".equals(item.name()))
                .findFirst().orElseThrow();
        assertEquals(425L, medicineView.sellingPriceCents());
        assertEquals(210L, medicineView.costPriceCents());
        assertEquals("VIEW-BARCODE", medicineView.barcode());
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
    void daoWritesRollBackAsOneUnitOnRealEncryptedDatabase() throws Exception {
        String patientNumber = "ROLLBACK-INTEGRATION-1";
        assertThrows(java.sql.SQLException.class, () -> TransactionManager.run(connection -> {
            PatientDAO.add(connection, new Patient(0L, patientNumber,
                    "Rollback Boundary Patient", null, null, null, null, null));
            throw new java.sql.SQLException("Simulated failure after first DAO write");
        }));
        assertEquals(0, PatientDAO.search("Rollback Boundary Patient").size(),
                "A failed unit of work must not leave a partially committed DAO write.");
    }

    @Test
    void historicalUncostedDispensingRequiresAdminReviewAndAuditTrail() throws Exception {
        Medicine medicine = new Medicine(0, "Uncosted Review Medicine", "10 mg", 9.00, 10,
                null, "UNCOSTED-BATCH", java.time.LocalDate.now().plusYears(1).toString(),
                null, null, "Other", 0.00, "Tablet");
        MedicineDAO.add(medicine, 5);
        Medicine saved = MedicineDAO.searchMedicine("Uncosted Review Medicine").get(0);
        long dispensingId;
        try (Connection connection = Database.getConnection();
             PreparedStatement insert = connection.prepareStatement(
                     "INSERT INTO dispensing(medicine_id,quantity,dispensed_by,dispensed_at,"
                             + "unit_price_cents,total_cents,unit_cost_cents) "
                             + "VALUES(?,2,'integration-test',CURRENT_TIMESTAMP,900,1800,NULL)",
                     Statement.RETURN_GENERATED_KEYS)) {
            insert.setInt(1, saved.getId());
            assertEquals(1, insert.executeUpdate());
            try (ResultSet keys = insert.getGeneratedKeys()) {
                assertTrue(keys.next());
                dispensingId = keys.getLong(1);
            }
        }

        UserDAO.createUser("cost_review_admin", "StrongPass1!".toCharArray(), "ADMIN", "test");
        User administrator = UserDAO.authenticate("cost_review_admin", "StrongPass1!".toCharArray());
        assertNotNull(administrator);

        var candidate = medipharm.services.UncostedTransactionService.findCandidates().stream()
                .filter(item -> item.source() == medipharm.services.UncostedTransactionService.Source.DISPENSING
                        && item.lineId() == dispensingId)
                .findFirst().orElseThrow();
        assertNull(candidate.suggestedUnitCostCents(),
                "No purchase history means the system must not invent a suggested cost.");

        medipharm.services.UncostedTransactionService.applyReviewedCost(candidate.source(),
                candidate.lineId(), 275L, administrator);
        try (Connection connection = Database.getConnection();
             PreparedStatement query = connection.prepareStatement(
                     "SELECT unit_cost_cents FROM dispensing WHERE id=?")) {
            query.setLong(1, dispensingId);
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next());
                assertEquals(275L, result.getLong(1));
            }
        }
        try (Connection connection = Database.getConnection();
             PreparedStatement query = connection.prepareStatement(
                     "SELECT COUNT(*) FROM audit_log WHERE action='HISTORICAL_COST_CORRECTED' "
                             + "AND details LIKE ?")) {
            query.setString(1, "%line_id=" + dispensingId + "%");
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next());
                assertEquals(1, result.getInt(1));
            }
        }
    }

    @Test
    void salesDispensingAndPurchasingServicesPersistAgainstEncryptedDatabase() throws Exception {
        UserDAO.createUser("integration_cashier", "StrongPass1!".toCharArray(), "CASHIER", "integration-test");
        User cashier = UserDAO.authenticate("integration_cashier", "StrongPass1!".toCharArray());
        assertNotNull(cashier);

        Medicine posMedicine = new Medicine(0, "Integration POS Medicine", "20 mg", 5.00, 10,
                null, "POS-INTEGRATION-BATCH", java.time.LocalDate.now().plusYears(1).toString(),
                null, null, "Other", 2.00, "Tablet");
        MedicineDAO.add(posMedicine, 5);
        Medicine savedPosMedicine = MedicineDAO.searchMedicine("Integration POS Medicine").get(0);
        var sale = medipharm.services.SalesService.checkout(cashier,
                java.util.List.of(new medipharm.models.SaleLine(savedPosMedicine.getId(),
                        savedPosMedicine.getName(), savedPosMedicine.getStrength(),
                        savedPosMedicine.getBatch(), 2, savedPosMedicine.getPrice())),
                0.00, 10.00, "CASH");
        assertEquals(8, MedicineDAO.searchMedicine("Integration POS Medicine").get(0).getStock());
        try (Connection connection = Database.getConnection();
             PreparedStatement query = connection.prepareStatement(
                     "SELECT si.unit_cost_cents,sp.amount_cents FROM sale_items si "
                             + "JOIN sale_payments sp ON sp.sale_id=si.sale_id WHERE si.sale_id=?")) {
            query.setLong(1, sale.saleId());
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next());
                assertEquals(200L, result.getLong(1));
                assertEquals(1_000L, result.getLong(2));
            }
        }

        medipharm.services.PurchasingService.addSupplier("Integration Supplier", null,
                "0700000000", null, null);
        int supplierId;
        try (Connection connection = Database.getConnection();
             PreparedStatement query = connection.prepareStatement(
                     "SELECT id FROM suppliers WHERE name='Integration Supplier' ORDER BY id DESC LIMIT 1");
             ResultSet result = query.executeQuery()) {
            assertTrue(result.next());
            supplierId = result.getInt(1);
        }
        long purchaseId = medipharm.services.PurchasingService.receiveFromForm(supplierId,
                "INTEGRATION-INVOICE", savedPosMedicine.getId(), "5", "3.00", cashier.username);
        assertTrue(purchaseId > 0);
        assertEquals(13, MedicineDAO.searchMedicine("Integration POS Medicine").get(0).getStock());

        Medicine firstBatch = new Medicine(0, "Integration FEFO Medicine", "5 mg", 4.00, 3,
                null, "FEFO-FIRST", java.time.LocalDate.now().plusMonths(2).toString(),
                null, null, "Other", 1.50, "Capsule");
        Medicine secondBatch = new Medicine(0, "Integration FEFO Medicine", "5 mg", 4.50, 4,
                null, "FEFO-SECOND", java.time.LocalDate.now().plusMonths(4).toString(),
                null, null, "Other", 1.75, "Capsule");
        MedicineDAO.add(firstBatch, 5);
        MedicineDAO.add(secondBatch, 5);
        int selectedId = MedicineDAO.searchMedicine("Integration FEFO Medicine").stream()
                .filter(item -> "FEFO-FIRST".equals(item.getBatch())).findFirst().orElseThrow().getId();
        var dispensing = medipharm.services.DispensingService.dispenseFEFOFromForm(
                selectedId, null, "4", cashier.username, null, null);
        assertEquals(2, dispensing.transactionIds().size(),
                "FEFO dispensing across two batches must write one line per allocated batch.");
        assertEquals(0, MedicineDAO.searchMedicine("Integration FEFO Medicine").stream()
                .filter(item -> "FEFO-FIRST".equals(item.getBatch())).findFirst().orElseThrow().getStock());
        assertEquals(3, MedicineDAO.searchMedicine("Integration FEFO Medicine").stream()
                .filter(item -> "FEFO-SECOND".equals(item.getBatch())).findFirst().orElseThrow().getStock());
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
