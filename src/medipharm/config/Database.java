package medipharm.config;

import medipharm.security.PasswordHasher;
import medipharm.security.DatabaseKeyStore;
import com.bloomberg.selekt.jdbc.driver.EncryptionKeySource;
import com.bloomberg.selekt.jdbc.driver.SelektDataSource;
import java.io.IOException;
import java.io.FileNotFoundException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.sql.*;
import java.util.*;

public final class Database {
    private static volatile Path DATA_DIR = resolveDataDirectory();
    private static volatile Path DATABASE_FILE = DATA_DIR.resolve("Medipharm.db");
    private static volatile SelektDataSource dataSource;
    private static volatile char[] encryptionKey;

    private static Path resolveDataDirectory() {
        String configured = System.getProperty("medipharm.dataDir");
        if (configured == null || configured.isBlank()) configured = System.getenv("MEDIPHARM_DATA_DIR");
        return configured == null || configured.isBlank()
                ? Path.of(System.getProperty("user.home"), ".medipharm").toAbsolutePath().normalize()
                : Path.of(configured.trim()).toAbsolutePath().normalize();
    }
    private Database() {}

    private static synchronized void refreshDataDirectory() throws SQLException {
        Path resolved = resolveDataDirectory();
        if (!resolved.equals(DATA_DIR)) {
            closeDataSource();
            DATA_DIR = resolved;
            DATABASE_FILE = resolved.resolve("Medipharm.db");
            if (encryptionKey != null) Arrays.fill(encryptionKey, '\0');
            encryptionKey = null;
        }
    }

    private static synchronized char[] getEncryptionKey() throws SQLException {
        if (encryptionKey == null) encryptionKey = DatabaseKeyStore.loadOrCreate(DATABASE_FILE);
        return encryptionKey;
    }

    private static SelektDataSource createDataSource(Path file, char[] key) throws SQLException {
        SelektDataSource created = new SelektDataSource();
        try {
            created.setDatabasePath(file.toAbsolutePath().normalize().toString());
            created.setForeignKeys(true);
            created.setBusyTimeout(10_000);
            created.setJournalMode("WAL");
            if (key != null) {
                char[] keyCopy = key.clone();
                try {
                    created.setEncryption(new EncryptionKeySource.Literal(keyCopy));
                } finally {
                    Arrays.fill(keyCopy, '\0');
                }
            }
            return created;
        } catch (RuntimeException failure) {
            created.close();
            throw new SQLException("Could not configure the encrypted MEDIPHARM database connection.", failure);
        }
    }

    private static synchronized SelektDataSource getDataSource() throws SQLException {
        refreshDataDirectory();
        if (dataSource == null || dataSource.isClosed()) {
            try {
                Files.createDirectories(DATA_DIR);
            } catch (IOException e) {
                throw new SQLException("Cannot create Medipharm data directory: " + DATA_DIR, e);
            }
            dataSource = createDataSource(DATABASE_FILE, getEncryptionKey());
        }
        return dataSource;
    }

    public static Connection getConnection() throws SQLException {
        Connection connection = getDataSource().getConnection();
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA synchronous=NORMAL");
            return connection;
        } catch (SQLException failure) {
            try { connection.close(); } catch (SQLException closeFailure) { failure.addSuppressed(closeFailure); }
            throw failure;
        }
    }

    /**
     * Selekt keeps a database-scoped native connection pool. Close it before replacing
     * the database file so subsequent connections cannot reuse handles to the old inode.
     */
    private static synchronized void closeDataSource() {
        if (dataSource != null) {
            dataSource.close();
            dataSource = null;
        }
    }

    public static void shutdown() throws SQLException {
        try {
            if (dataSource != null && !dataSource.isClosed()) checkpoint();
        } finally {
            closeDataSource();
            synchronized (Database.class) {
            if (encryptionKey != null) Arrays.fill(encryptionKey, '\0');
                encryptionKey = null;
            }
        }
    }

    /**
     * Converts a legacy plaintext SQLite file before any application DAO can open it.
     * The original remains untouched until encrypted output and an encrypted safety
     * copy both pass SQLCipher integrity validation.
     */
    private static void ensureEncryptedDatabase() throws SQLException {
        char[] key = getEncryptionKey().clone();
        try {
            if (!Files.exists(DATABASE_FILE)) return;
            if (DatabaseKeyStore.isPlaintextDatabase(DATABASE_FILE)) {
                migratePlaintextDatabase(key);
            } else {
                validateEncryptedDatabase(DATABASE_FILE, key);
            }
        } catch (IOException error) {
            throw new SQLException("Could not safely inspect or migrate the MEDIPHARM database.", error);
        } finally {
            Arrays.fill(key, '\0');
        }
    }

    private static void migratePlaintextDatabase(char[] key) throws SQLException, IOException {
        Files.createDirectories(DATA_DIR);
        closeDataSource();

        Path encryptedTemporary = DATA_DIR.resolve("Medipharm-encrypted-" + UUID.randomUUID() + ".tmp");
        Path encryptedSafetyCopy = DATA_DIR.resolve("Medipharm-before-encryption-" + UUID.randomUUID() + ".db");
        SelektDataSource plaintextSource = createDataSource(DATABASE_FILE, null);
        boolean safetyCopyValidated = false;
        try {
            try (Connection connection = plaintextSource.getConnection();
                 Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA wal_checkpoint(TRUNCATE)");
                exportDatabase(connection, encryptedTemporary, "enc", key);
                exportDatabase(connection, encryptedSafetyCopy, "safe", key);
                statement.execute("PRAGMA wal_checkpoint(TRUNCATE)");
            }
        } catch (SQLException | IOException failure) {
            Files.deleteIfExists(encryptedTemporary);
            Files.deleteIfExists(encryptedSafetyCopy);
            throw failure;
        } finally {
            plaintextSource.close();
        }

        try {
            validateEncryptedDatabase(encryptedTemporary, key);
            validateEncryptedDatabase(encryptedSafetyCopy, key);
            safetyCopyValidated = true;

            closeDataSource();
            deleteDatabaseSidecars();
            moveDatabaseFile(encryptedTemporary, DATABASE_FILE);
            validateEncryptedDatabase(DATABASE_FILE, key);
        } catch (SQLException | IOException failure) {
            Files.deleteIfExists(encryptedTemporary);
            if (safetyCopyValidated && Files.isRegularFile(encryptedSafetyCopy)) {
                try {
                    closeDataSource();
                    Path rollback = DATA_DIR.resolve("Medipharm-encryption-rollback-" + UUID.randomUUID() + ".tmp");
                    Files.copy(encryptedSafetyCopy, rollback, StandardCopyOption.REPLACE_EXISTING);
                    deleteDatabaseSidecars();
                    moveDatabaseFile(rollback, DATABASE_FILE);
                    validateEncryptedDatabase(DATABASE_FILE, key);
                } catch (Exception rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            } else {
                Files.deleteIfExists(encryptedSafetyCopy);
            }
            throw failure;
        }
    }

    private static void validateEncryptedDatabase(Path file, char[] key) throws SQLException, IOException {
        if (!Files.isRegularFile(file) || DatabaseKeyStore.isPlaintextDatabase(file)) {
            throw new SQLException("The database encryption check failed: the file is missing or still has a plaintext SQLite header.");
        }
        SelektDataSource candidate = createDataSource(file, key);
        try {
            try (Connection connection = candidate.getConnection();
                 Statement statement = connection.createStatement()) {
                try (ResultSet cipher = statement.executeQuery("PRAGMA cipher_version")) {
                    if (!cipher.next() || cipher.getString(1) == null || cipher.getString(1).isBlank()) {
                        throw new SQLException("The SQLCipher engine did not confirm an encrypted database connection.");
                    }
                }
                try (ResultSet integrity = statement.executeQuery("PRAGMA integrity_check")) {
                    if (!integrity.next() || !"ok".equalsIgnoreCase(integrity.getString(1))) {
                        throw new SQLException("The encrypted database failed its integrity check.");
                    }
                }
            }
        } finally {
            candidate.close();
        }
    }

    private static void exportDatabase(Connection source, Path destination, String alias, char[] key)
            throws SQLException, IOException {
        Path target = destination.toAbsolutePath().normalize();
        if (Files.exists(target)) throw new FileAlreadyExistsException(target.toString());
        Path parent = target.getParent();
        if (parent != null) Files.createDirectories(parent);

        String escapedPath = target.toString().replace("'", "''");
        String rawKeyHex = new String(key, 2, key.length - 2);
        String keyLiteral = "\"x'" + rawKeyHex + "'\"";
        boolean restoreAutoCommit = source.getAutoCommit();
        boolean attached = false;
        if (restoreAutoCommit) source.setAutoCommit(false);
        try (Statement statement = source.createStatement()) {
            try (ResultSet attachResult = statement.executeQuery(
                    "ATTACH DATABASE '" + escapedPath + "' AS " + alias + " KEY " + keyLiteral)) {
                while (attachResult.next()) { /* ATTACH has no result rows; execute it in the JDBC session. */ }
            }
            attached = true;
            boolean attachedDatabaseVisible = false;
            try (ResultSet databases = statement.executeQuery("PRAGMA database_list")) {
                while (databases.next()) {
                    if (alias.equalsIgnoreCase(databases.getString("name"))) {
                        attachedDatabaseVisible = true;
                        break;
                    }
                }
            }
            if (!attachedDatabaseVisible) {
                throw new SQLException("SQLCipher ATTACH did not retain the target database on the active connection.");
            }
            try (ResultSet exported = statement.executeQuery(
                    "SELECT sqlcipher_export('" + alias + "','main')")) {
                if (!exported.next()) throw new SQLException("SQLCipher did not complete the database export.");
            }
            try (ResultSet detachResult = statement.executeQuery("DETACH DATABASE " + alias)) {
                while (detachResult.next()) { /* DETACH has no result rows. */ }
            }
            attached = false;
            source.commit();
        } catch (SQLException | RuntimeException failure) {
            try { source.rollback(); } catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
            throw failure;
        } finally {
            if (attached) {
                try (Statement detach = source.createStatement()) {
                    try (ResultSet detached = detach.executeQuery("DETACH DATABASE " + alias)) {
                        while (detached.next()) { /* DETACH has no result rows. */ }
                    }
                } catch (SQLException ignored) { }
            }
            if (restoreAutoCommit) source.setAutoCommit(true);
        }
    }

    private static void deleteDatabaseSidecars() throws IOException {
        Files.deleteIfExists(DATABASE_FILE.resolveSibling(DATABASE_FILE.getFileName() + "-wal"));
        Files.deleteIfExists(DATABASE_FILE.resolveSibling(DATABASE_FILE.getFileName() + "-shm"));
        Files.deleteIfExists(DATABASE_FILE.resolveSibling(DATABASE_FILE.getFileName() + "-journal"));
    }

    private static void moveDatabaseFile(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static void initialize() throws SQLException {
        refreshDataDirectory();
        ensureEncryptedDatabase();
        try(Connection c=getConnection();Statement s=c.createStatement()){
            // WAL is persistent in the database file. Configure it once at startup,
            // not on every connection acquisition.
            s.execute("PRAGMA journal_mode=WAL");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY AUTOINCREMENT,username TEXT NOT NULL UNIQUE,password_hash TEXT,password_salt TEXT,role TEXT NOT NULL DEFAULT 'CASHIER',active INTEGER NOT NULL DEFAULT 1,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,must_change_password INTEGER NOT NULL DEFAULT 0)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS medicines(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,strength TEXT,price REAL NOT NULL DEFAULT 0 CHECK(price>=0),stock INTEGER NOT NULL DEFAULT 0 CHECK(stock>=0),voucher TEXT,batch TEXT,expiry TEXT,entry_date TEXT NOT NULL DEFAULT CURRENT_DATE,low_stock_level INTEGER NOT NULL DEFAULT 10)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS patients(id INTEGER PRIMARY KEY AUTOINCREMENT,patient_number TEXT UNIQUE,full_name TEXT NOT NULL,phone TEXT,age INTEGER,sex TEXT,allergies TEXT,notes TEXT,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS dispensing(id INTEGER PRIMARY KEY AUTOINCREMENT,medicine_id INTEGER NOT NULL,patient_id INTEGER,quantity INTEGER NOT NULL CHECK(quantity>0),unit_price REAL NOT NULL,total REAL NOT NULL,dispensed_by TEXT,diagnosis TEXT,prescription_ref TEXT,dispensed_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,unit_cost REAL,FOREIGN KEY(medicine_id) REFERENCES medicines(id),FOREIGN KEY(patient_id) REFERENCES patients(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS suppliers(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,contact_person TEXT,phone TEXT,email TEXT,address TEXT,created_at TEXT DEFAULT CURRENT_TIMESTAMP)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS purchases(id INTEGER PRIMARY KEY AUTOINCREMENT,supplier_id INTEGER,invoice_number TEXT,medicine_id INTEGER NOT NULL,quantity INTEGER NOT NULL CHECK(quantity>0),unit_cost REAL NOT NULL CHECK(unit_cost>=0),purchased_at TEXT DEFAULT CURRENT_TIMESTAMP,received_by TEXT,FOREIGN KEY(supplier_id) REFERENCES suppliers(id),FOREIGN KEY(medicine_id) REFERENCES medicines(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS audit_log(id INTEGER PRIMARY KEY AUTOINCREMENT,username TEXT,action TEXT NOT NULL,details TEXT,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            addColumnIfMissing(c,"users","password_hash","TEXT");addColumnIfMissing(c,"users","password_salt","TEXT");addColumnIfMissing(c,"users","must_change_password","INTEGER NOT NULL DEFAULT 1");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS login_attempts(username_key TEXT PRIMARY KEY,failed_attempts INTEGER NOT NULL DEFAULT 0,locked_until TEXT,last_attempt_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS password_history(id INTEGER PRIMARY KEY AUTOINCREMENT,user_id INTEGER NOT NULL,password_hash TEXT NOT NULL,password_salt TEXT NOT NULL,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_password_history_user ON password_history(user_id,created_at)");
            addColumnIfMissing(c,"medicines","low_stock_level","INTEGER NOT NULL DEFAULT 10");
            addColumnIfMissing(c,"medicines","deleted_at","TEXT");
            addColumnIfMissing(c,"medicines","updated_at","TEXT");
            addColumnIfMissing(c,"patients","updated_at","TEXT");
            addColumnIfMissing(c,"users","updated_at","TEXT");
            addColumnIfMissing(c,"suppliers","updated_at","TEXT");
            addColumnIfMissing(c,"dispensing","updated_at","TEXT");
            addColumnIfMissing(c,"purchases","updated_at","TEXT");addColumnIfMissing(c,"medicines","barcode","TEXT");addColumnIfMissing(c,"medicines","category","TEXT");addColumnIfMissing(c,"medicines","cost_price","REAL NOT NULL DEFAULT 0");addColumnIfMissing(c,"medicines","dosage_form","TEXT");
            addColumnIfMissing(c,"dispensing","patient_id","INTEGER REFERENCES patients(id)");addColumnIfMissing(c,"dispensing","diagnosis","TEXT");addColumnIfMissing(c,"dispensing","prescription_ref","TEXT");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS sales(id INTEGER PRIMARY KEY AUTOINCREMENT,receipt_no TEXT NOT NULL UNIQUE,cashier_user_id INTEGER,cashier_username TEXT NOT NULL,subtotal REAL NOT NULL,discount REAL NOT NULL DEFAULT 0,total REAL NOT NULL,amount_paid REAL NOT NULL,change_due REAL NOT NULL DEFAULT 0,payment_method TEXT NOT NULL,status TEXT NOT NULL DEFAULT 'COMPLETED',created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(cashier_user_id) REFERENCES users(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS sale_items(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,medicine_id INTEGER NOT NULL,medicine_name TEXT NOT NULL,strength TEXT,batch TEXT,quantity INTEGER NOT NULL CHECK(quantity>0),unit_price REAL NOT NULL,line_total REAL NOT NULL,unit_cost REAL,FOREIGN KEY(sale_id) REFERENCES sales(id) ON DELETE CASCADE,FOREIGN KEY(medicine_id) REFERENCES medicines(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS sale_payments(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,payment_method TEXT NOT NULL,amount REAL NOT NULL,reference TEXT,paid_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(sale_id) REFERENCES sales(id) ON DELETE CASCADE)");
            addColumnIfMissing(c,"sales","updated_at","TEXT");
            addColumnIfMissing(c,"sale_items","unit_cost","REAL");addColumnIfMissing(c,"dispensing","unit_cost","REAL");
            // Integer minor-unit columns are the canonical money representation.
            addColumnIfMissing(c,"medicines","price_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"medicines","cost_price_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"dispensing","unit_price_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"dispensing","total_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"dispensing","unit_cost_cents","INTEGER");
            addColumnIfMissing(c,"purchases","unit_cost_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"sales","subtotal_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"sales","discount_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"sales","total_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"sales","amount_paid_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"sales","change_due_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"sale_items","unit_price_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"sale_items","line_total_cents","INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(c,"sale_items","unit_cost_cents","INTEGER");
            addColumnIfMissing(c,"sale_payments","amount_cents","INTEGER NOT NULL DEFAULT 0");
            migrateLegacyMedicineTable(c);
            migrateMoneyToMinorUnits(c);
            createMoneyConsistencyTriggers(c);
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_medicines_barcode ON medicines(barcode)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_medicines_name ON medicines(name COLLATE NOCASE)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_dispensing_medicine ON dispensing(medicine_id)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_dispensing_patient ON dispensing(patient_id)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_dispensing_dispensed_at ON dispensing(dispensed_at)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_patients_name ON patients(full_name COLLATE NOCASE)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_patients_number ON patients(patient_number)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_patients_phone ON patients(phone)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_purchases_date ON purchases(purchased_at)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_sales_created ON sales(created_at)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_sale_items_sale ON sale_items(sale_id)");
            createUpdatedAtTriggers(c);
            migrateLegacyUsers(c);bootstrapAdministrator(c);
        }
    }
    private static void migrateMoneyToMinorUnits(Connection c) throws SQLException {
        String[] statements = {
            "UPDATE medicines SET price_cents=CAST(ROUND(price*100) AS INTEGER) WHERE price_cents=0 AND price>0",
            "UPDATE medicines SET cost_price_cents=CAST(ROUND(cost_price*100) AS INTEGER) WHERE cost_price_cents=0 AND cost_price>0",
            "UPDATE dispensing SET unit_price_cents=CAST(ROUND(unit_price*100) AS INTEGER) WHERE unit_price_cents=0 AND unit_price>0",
            "UPDATE dispensing SET total_cents=CAST(ROUND(total*100) AS INTEGER) WHERE total_cents=0 AND total>0",
            "UPDATE dispensing SET unit_cost_cents=CAST(ROUND(unit_cost*100) AS INTEGER) WHERE unit_cost_cents IS NULL AND unit_cost IS NOT NULL",
            "UPDATE purchases SET unit_cost_cents=CAST(ROUND(unit_cost*100) AS INTEGER) WHERE unit_cost_cents=0 AND unit_cost>0",
            "UPDATE sales SET subtotal_cents=CAST(ROUND(subtotal*100) AS INTEGER) WHERE subtotal_cents=0 AND subtotal>0",
            "UPDATE sales SET discount_cents=CAST(ROUND(discount*100) AS INTEGER) WHERE discount_cents=0 AND discount>0",
            "UPDATE sales SET total_cents=CAST(ROUND(total*100) AS INTEGER) WHERE total_cents=0 AND total>0",
            "UPDATE sales SET amount_paid_cents=CAST(ROUND(amount_paid*100) AS INTEGER) WHERE amount_paid_cents=0 AND amount_paid>0",
            "UPDATE sales SET change_due_cents=CAST(ROUND(change_due*100) AS INTEGER) WHERE change_due_cents=0 AND change_due>0",
            "UPDATE sale_items SET unit_price_cents=CAST(ROUND(unit_price*100) AS INTEGER) WHERE unit_price_cents=0 AND unit_price>0",
            "UPDATE sale_items SET line_total_cents=CAST(ROUND(line_total*100) AS INTEGER) WHERE line_total_cents=0 AND line_total>0",
            "UPDATE sale_items SET unit_cost_cents=CAST(ROUND(unit_cost*100) AS INTEGER) WHERE unit_cost_cents IS NULL AND unit_cost IS NOT NULL",
            "UPDATE sale_payments SET amount_cents=CAST(ROUND(amount*100) AS INTEGER) WHERE amount_cents=0 AND amount>0"
        };
        try (Statement s = c.createStatement()) {
            for (String sql : statements) s.executeUpdate(sql);
        }
    }

    private static void createMoneyConsistencyTriggers(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("CREATE TRIGGER IF NOT EXISTS trg_dispensing_total_insert AFTER INSERT ON dispensing "
                    + "FOR EACH ROW BEGIN UPDATE dispensing SET total_cents=NEW.unit_price_cents*NEW.quantity, "
                    + "total=ROUND((NEW.unit_price_cents*NEW.quantity)/100.0,2) WHERE id=NEW.id; END");
            s.execute("CREATE TRIGGER IF NOT EXISTS trg_dispensing_total_update AFTER UPDATE OF quantity,unit_price_cents ON dispensing "
                    + "FOR EACH ROW BEGIN UPDATE dispensing SET total_cents=NEW.unit_price_cents*NEW.quantity, "
                    + "total=ROUND((NEW.unit_price_cents*NEW.quantity)/100.0,2) WHERE id=NEW.id; END");
            s.execute("CREATE TRIGGER IF NOT EXISTS trg_sale_items_total_insert AFTER INSERT ON sale_items "
                    + "FOR EACH ROW BEGIN UPDATE sale_items SET line_total_cents=NEW.unit_price_cents*NEW.quantity, "
                    + "line_total=ROUND((NEW.unit_price_cents*NEW.quantity)/100.0,2) WHERE id=NEW.id; END");
            s.execute("CREATE TRIGGER IF NOT EXISTS trg_sale_items_total_update AFTER UPDATE OF quantity,unit_price_cents ON sale_items "
                    + "FOR EACH ROW BEGIN UPDATE sale_items SET line_total_cents=NEW.unit_price_cents*NEW.quantity, "
                    + "line_total=ROUND((NEW.unit_price_cents*NEW.quantity)/100.0,2) WHERE id=NEW.id; END");
        }
    }

    private static void createUpdatedAtTriggers(Connection c) throws SQLException {
        String[][] tables = {{"medicines","id"},{"patients","id"},{"users","id"},{"suppliers","id"},
                {"sales","id"},{"dispensing","id"},{"purchases","id"}};
        for (String[] table : tables) {
            String name = table[0];
            String trigger = "trg_" + name + "_updated_at";
            try (Statement s = c.createStatement()) {
                s.execute("CREATE TRIGGER IF NOT EXISTS " + trigger + " AFTER UPDATE ON " + name
                        + " FOR EACH ROW WHEN NEW.updated_at = OLD.updated_at BEGIN UPDATE " + name
                        + " SET updated_at=strftime('%Y-%m-%d %H:%M:%f','now') WHERE " + table[1]
                        + "=NEW." + table[1] + "; END");
            }
        }
    }

    public static void checkpoint() throws SQLException {
        try (Connection c = getConnection(); Statement s = c.createStatement()) {
            s.execute("PRAGMA wal_checkpoint(TRUNCATE)");
        }
    }

    /** Validates and restores an encrypted backup; a pre-restore encrypted snapshot is retained. */
    public static Path restoreFrom(Path source) throws SQLException, IOException {
        if (source == null) throw new IllegalArgumentException("Choose a database backup file.");
        Path backup = source.toAbsolutePath().normalize();
        if (!Files.isRegularFile(backup)) throw new FileNotFoundException("The selected backup file does not exist.");
        if (backup.equals(DATABASE_FILE.toAbsolutePath().normalize()))
            throw new IllegalArgumentException("The live database cannot be restored over itself.");

        char[] key = getEncryptionKey().clone();
        Path convertedLegacyBackup = null;
        Path temporary = null;
        Path rollback = null;
        try {
            Path restoreSource = backup;
            if (DatabaseKeyStore.isPlaintextDatabase(backup)) {
                convertedLegacyBackup = DATA_DIR.resolve("Medipharm-legacy-restore-" + UUID.randomUUID() + ".tmp");
                SelektDataSource plaintextBackup = createDataSource(backup, null);
                try (Connection connection = plaintextBackup.getConnection()) {
                    exportDatabase(connection, convertedLegacyBackup, "enc", key);
                } finally {
                    plaintextBackup.close();
                }
                validateEncryptedDatabase(convertedLegacyBackup, key);
                restoreSource = convertedLegacyBackup;
            } else {
                validateEncryptedDatabase(backup, key);
            }
            validateMedipharmDatabase(restoreSource, key);

            Files.createDirectories(DATA_DIR);
            checkpoint();
            rollback = DATA_DIR.resolve("Medipharm-before-restore-" + UUID.randomUUID() + ".db");
            backupTo(rollback);

            temporary = Files.createTempFile(DATA_DIR, "Medipharm-restore-", ".tmp");
            Files.copy(restoreSource, temporary, StandardCopyOption.REPLACE_EXISTING);
            closeDataSource();
            deleteDatabaseSidecars();
            moveDatabaseFile(temporary, DATABASE_FILE);
            temporary = null;

            validateEncryptedDatabase(DATABASE_FILE, key);
            return rollback;
        } catch (SQLException | IOException | RuntimeException failure) {
            if (temporary != null) Files.deleteIfExists(temporary);
            if (rollback != null && Files.isRegularFile(rollback)) {
                try {
                    closeDataSource();
                    Path rollbackTemporary = DATA_DIR.resolve("Medipharm-restore-rollback-" + UUID.randomUUID() + ".tmp");
                    Files.copy(rollback, rollbackTemporary, StandardCopyOption.REPLACE_EXISTING);
                    deleteDatabaseSidecars();
                    moveDatabaseFile(rollbackTemporary, DATABASE_FILE);
                    validateEncryptedDatabase(DATABASE_FILE, key);
                } catch (Exception rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            throw failure;
        } finally {
            if (convertedLegacyBackup != null) Files.deleteIfExists(convertedLegacyBackup);
            Arrays.fill(key, '\0');
        }
    }

    private static void validateMedipharmDatabase(Path file, char[] key) throws SQLException, IOException {
        SelektDataSource candidate = createDataSource(file, key);
        try {
            try (Connection connection = candidate.getConnection();
                 Statement statement = connection.createStatement()) {
                try (ResultSet check = statement.executeQuery("PRAGMA integrity_check")) {
                    if (!check.next() || !"ok".equalsIgnoreCase(check.getString(1))) {
                        throw new SQLException("The selected backup failed SQLCipher integrity validation.");
                    }
                }
                try (PreparedStatement query = connection.prepareStatement(
                        "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name IN ('users','medicines','patients')");
                     ResultSet result = query.executeQuery()) {
                    if (!result.next() || result.getInt(1) != 3) {
                        throw new SQLException("The selected file is not a MEDIPHARM database backup.");
                    }
                }
                statement.execute("PRAGMA wal_checkpoint(TRUNCATE)");
            }
        } finally {
            candidate.close();
        }
    }

    /** Creates a standalone encrypted backup using SQLCipher's export facility. */
    public static Path backupTo(Path destination) throws SQLException, IOException {
        if (destination == null) throw new IllegalArgumentException("A backup destination is required.");
        Path target = destination.toAbsolutePath().normalize();
        if (target.equals(DATABASE_FILE.toAbsolutePath().normalize()))
            throw new IllegalArgumentException("Backup destination cannot be the live database file.");
        if (Files.exists(target)) throw new FileAlreadyExistsException(target.toString());
        Path parent = target.getParent();
        if (parent != null) Files.createDirectories(parent);

        char[] key = getEncryptionKey().clone();
        try {
            try (Connection connection = getConnection()) {
                exportDatabase(connection, target, "bak", key);
            }
            validateEncryptedDatabase(target, key);
            validateMedipharmDatabase(target, key);
            return target;
        } catch (SQLException | IOException | RuntimeException failure) {
            Files.deleteIfExists(target);
            throw failure;
        } finally {
            Arrays.fill(key, '\0');
        }
    }

    private static boolean tableExists(Connection c,String name)throws SQLException{try(PreparedStatement p=c.prepareStatement("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?")){p.setString(1,name);try(ResultSet r=p.executeQuery()){return r.next();}}}
    private static boolean columnExists(Connection c,String table,String column)throws SQLException{try(Statement s=c.createStatement();ResultSet r=s.executeQuery("PRAGMA table_info("+table+")")){while(r.next())if(column.equalsIgnoreCase(r.getString("name")))return true;}return false;}
    private static void addColumnIfMissing(Connection c,String table,String column,String definition)throws SQLException{
        boolean added = false;
        if(!columnExists(c,table,column)) {
            try(Statement s=c.createStatement()) {
                s.execute("ALTER TABLE "+table+" ADD COLUMN "+column+" "+definition);
                added = true;
            }
        }
        // SQLite rejects non-constant defaults in ALTER TABLE ADD COLUMN.
        // Backfill updated_at separately; triggers maintain it on later updates.
        if ("updated_at".equalsIgnoreCase(column) && added) {
            try(Statement s=c.createStatement()) {
                s.executeUpdate("UPDATE "+table+" SET updated_at=CURRENT_TIMESTAMP WHERE updated_at IS NULL OR updated_at=''");
            }
        }
    }
    private static void migrateLegacyMedicineTable(Connection c)throws SQLException{if(!tableExists(c,"medicine"))return;try(Statement s=c.createStatement()){s.executeUpdate("INSERT OR IGNORE INTO medicines(id,name,price,stock,expiry) SELECT id,name,COALESCE(price,0),COALESCE(quantity,0),expiry_date FROM medicine");}}
    private static void migrateLegacyUsers(Connection c)throws SQLException{
        if(!columnExists(c,"users","password"))return;
        List<Integer> ids=new ArrayList<>();List<char[]> passwords=new ArrayList<>();
        try(PreparedStatement p=c.prepareStatement("SELECT id,password FROM users WHERE password IS NOT NULL AND (password_hash IS NULL OR password_hash='' OR password_salt IS NULL OR password_salt='')");ResultSet r=p.executeQuery()){while(r.next()){ids.add(r.getInt(1));passwords.add(r.getString(2).toCharArray());}}
        try {
            for(int i=0;i<ids.size();i++){char[] password=passwords.get(i);String salt=PasswordHasher.newSalt();try(PreparedStatement p=c.prepareStatement("UPDATE users SET password_hash=?,password_salt=? WHERE id=?")){p.setString(1,PasswordHasher.hash(password,salt));p.setString(2,salt);p.setInt(3,ids.get(i));p.executeUpdate();}}
        } finally { for(char[] password:passwords)Arrays.fill(password,'\0'); }
        try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT COUNT(*) FROM users WHERE password_hash IS NULL OR password_hash='' OR password_salt IS NULL OR password_salt=''")){if(r.next()&&r.getInt(1)>0)throw new SQLException("Some accounts have no usable password hash; legacy password data was retained.");}
        try(Statement s=c.createStatement()){s.execute("ALTER TABLE users DROP COLUMN password");}
    }
    private static void bootstrapAdministrator(Connection c)throws SQLException{
        try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT COUNT(*) FROM users WHERE role='ADMIN' AND active=1")){if(r.next()&&r.getInt(1)>0)return;}
        byte[] randomBytes=new byte[18];new SecureRandom().nextBytes(randomBytes);
        byte[] encoded=Base64.getUrlEncoder().withoutPadding().encode(randomBytes);
        char[] password=new char[encoded.length];
        for(int i=0;i<encoded.length;i++)password[i]=(char)(encoded[i]&0xff);
        Arrays.fill(randomBytes,(byte)0);Arrays.fill(encoded,(byte)0);
        Path credentials=DATA_DIR.resolve("INITIAL_ADMIN_CREDENTIALS.txt");
        byte[] fileBytes=null,prefixBytes=null,suffixBytes=null;
        boolean credentialsCreated=false;
        try {
            String prefix="Username: admin\nTemporary password: ";
            prefixBytes=prefix.getBytes(StandardCharsets.UTF_8);
            suffixBytes="\nChange this password immediately after first login.\n".getBytes(StandardCharsets.UTF_8);
            fileBytes=new byte[prefixBytes.length+password.length+suffixBytes.length];
            System.arraycopy(prefixBytes,0,fileBytes,0,prefixBytes.length);
            for(int i=0;i<password.length;i++)fileBytes[prefixBytes.length+i]=(byte)password[i];
            System.arraycopy(suffixBytes,0,fileBytes,prefixBytes.length+password.length,suffixBytes.length);
            try {
                Files.createFile(credentials, PosixFilePermissions.asFileAttribute(
                        EnumSet.of(PosixFilePermission.OWNER_READ,PosixFilePermission.OWNER_WRITE)));
            } catch(UnsupportedOperationException unsupported) {
                // Windows uses the inherited ACL of the current user's profile directory.
                Files.createFile(credentials);
            }
            credentialsCreated=true;
            Files.write(credentials,fileBytes,StandardOpenOption.WRITE);

            String salt=PasswordHasher.newSalt();
            String hash=PasswordHasher.hash(password,salt);
            try(PreparedStatement p=c.prepareStatement("INSERT INTO users(username,password_hash,password_salt,role,active,must_change_password) VALUES('admin',?,?,'ADMIN',1,1)")){
                p.setString(1,hash);p.setString(2,salt);p.executeUpdate();
            }
        } catch(Exception e) {
            if(credentialsCreated)try{Files.deleteIfExists(credentials);}catch(IOException cleanup){e.addSuppressed(cleanup);}
            if(e instanceof SQLException se)throw se;
            throw new SQLException("Could not securely initialize the administrator account.",e);
        } finally {
            Arrays.fill(password,'\0');
            if(fileBytes!=null)Arrays.fill(fileBytes,(byte)0);
            if(prefixBytes!=null)Arrays.fill(prefixBytes,(byte)0);
            if(suffixBytes!=null)Arrays.fill(suffixBytes,(byte)0);
        }
    }
    public static Path getDataDirectory(){return DATA_DIR;}
    public static Path getDatabaseFile(){return DATABASE_FILE;}
}
