package medipharm.config;

import medipharm.security.PasswordHasher;
import medipharm.security.DatabaseKeyStore;
import medipharm.security.SqlCipherNative;
import medipharm.security.SelektNativeLibraryLoader;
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
import java.util.concurrent.*;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class Database {
    private static final int CURRENT_SCHEMA_VERSION = 2;
    private static volatile Path DATA_DIR = resolveDataDirectory();
    private static volatile Path DATABASE_FILE = DATA_DIR.resolve("Medipharm.db");
    private static volatile SelektDataSource dataSource;
    private static volatile char[] encryptionKey;
    private static final Logger LOGGER = Logger.getLogger(Database.class.getName());
    private static ScheduledExecutorService walMaintenance;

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
        SelektNativeLibraryLoader.prepare();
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
        stopWalMaintenance();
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
        boolean safetyCopyValidated = false;
        try {
            SqlCipherNative.exportDatabase(DATABASE_FILE, encryptedTemporary, null, key);
            SqlCipherNative.exportDatabase(DATABASE_FILE, encryptedSafetyCopy, null, key);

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
            validateSchemaCompatibility(c);
            s.executeUpdate("CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY AUTOINCREMENT,username TEXT NOT NULL UNIQUE,password_hash TEXT,password_salt TEXT,role TEXT NOT NULL DEFAULT 'CASHIER',active INTEGER NOT NULL DEFAULT 1,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,must_change_password INTEGER NOT NULL DEFAULT 0)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS medicines(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,strength TEXT,stock INTEGER NOT NULL DEFAULT 0 CHECK(stock>=0),voucher TEXT,batch TEXT,expiry TEXT,entry_date TEXT NOT NULL DEFAULT CURRENT_DATE,low_stock_level INTEGER NOT NULL DEFAULT 10,price_cents INTEGER NOT NULL DEFAULT 0 CHECK(price_cents>=0),cost_price_cents INTEGER NOT NULL DEFAULT 0 CHECK(cost_price_cents>=0))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS patients(id INTEGER PRIMARY KEY AUTOINCREMENT,patient_number TEXT UNIQUE,full_name TEXT NOT NULL,phone TEXT,age INTEGER,sex TEXT,allergies TEXT,notes TEXT,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS dispensing(id INTEGER PRIMARY KEY AUTOINCREMENT,medicine_id INTEGER NOT NULL,patient_id INTEGER,quantity INTEGER NOT NULL CHECK(quantity>0),dispensed_by TEXT,diagnosis TEXT,prescription_ref TEXT,dispensed_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,unit_price_cents INTEGER NOT NULL DEFAULT 0 CHECK(unit_price_cents>=0),total_cents INTEGER NOT NULL DEFAULT 0 CHECK(total_cents>=0),unit_cost_cents INTEGER,FOREIGN KEY(medicine_id) REFERENCES medicines(id),FOREIGN KEY(patient_id) REFERENCES patients(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS suppliers(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,contact_person TEXT,phone TEXT,email TEXT,address TEXT,created_at TEXT DEFAULT CURRENT_TIMESTAMP)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS purchases(id INTEGER PRIMARY KEY AUTOINCREMENT,supplier_id INTEGER,invoice_number TEXT,medicine_id INTEGER NOT NULL,quantity INTEGER NOT NULL CHECK(quantity>0),purchased_at TEXT DEFAULT CURRENT_TIMESTAMP,received_by TEXT,unit_cost_cents INTEGER NOT NULL DEFAULT 0 CHECK(unit_cost_cents>=0),FOREIGN KEY(supplier_id) REFERENCES suppliers(id),FOREIGN KEY(medicine_id) REFERENCES medicines(id))");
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
            addColumnIfMissing(c,"purchases","updated_at","TEXT");addColumnIfMissing(c,"medicines","barcode","TEXT");addColumnIfMissing(c,"medicines","category","TEXT");addColumnIfMissing(c,"medicines","dosage_form","TEXT");
            addColumnIfMissing(c,"dispensing","patient_id","INTEGER REFERENCES patients(id)");addColumnIfMissing(c,"dispensing","diagnosis","TEXT");addColumnIfMissing(c,"dispensing","prescription_ref","TEXT");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS sales(id INTEGER PRIMARY KEY AUTOINCREMENT,receipt_no TEXT NOT NULL UNIQUE,cashier_user_id INTEGER,cashier_username TEXT NOT NULL,payment_method TEXT NOT NULL,status TEXT NOT NULL DEFAULT 'COMPLETED',created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,subtotal_cents INTEGER NOT NULL DEFAULT 0 CHECK(subtotal_cents>=0),discount_cents INTEGER NOT NULL DEFAULT 0 CHECK(discount_cents>=0),total_cents INTEGER NOT NULL DEFAULT 0 CHECK(total_cents>=0),amount_paid_cents INTEGER NOT NULL DEFAULT 0 CHECK(amount_paid_cents>=0),change_due_cents INTEGER NOT NULL DEFAULT 0 CHECK(change_due_cents>=0),FOREIGN KEY(cashier_user_id) REFERENCES users(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS sale_items(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,medicine_id INTEGER NOT NULL,medicine_name TEXT NOT NULL,strength TEXT,batch TEXT,quantity INTEGER NOT NULL CHECK(quantity>0),unit_price_cents INTEGER NOT NULL DEFAULT 0 CHECK(unit_price_cents>=0),line_total_cents INTEGER NOT NULL DEFAULT 0 CHECK(line_total_cents>=0),unit_cost_cents INTEGER,FOREIGN KEY(sale_id) REFERENCES sales(id) ON DELETE CASCADE,FOREIGN KEY(medicine_id) REFERENCES medicines(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS sale_payments(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,payment_method TEXT NOT NULL,reference TEXT,paid_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,amount_cents INTEGER NOT NULL DEFAULT 0 CHECK(amount_cents>=0),FOREIGN KEY(sale_id) REFERENCES sales(id) ON DELETE CASCADE)");
            addColumnIfMissing(c,"sales","updated_at","TEXT");
            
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
            migrateAndDropLegacyMoneyColumns(c);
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
            // Record the baseline schema only after every startup migration succeeds.
            // Future schema changes must increment CURRENT_SCHEMA_VERSION and add their
            // migration before advancing this marker.
            s.executeUpdate("CREATE TABLE IF NOT EXISTS schema_version(version INTEGER PRIMARY KEY,applied_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            applySchemaMigrations(c);
        }
        startWalMaintenance();
    }

    /**
     * SQLite's automatic checkpoint remains enabled. This passive maintenance
     * checkpoint runs every 15 minutes to keep long-running desktop sessions'
     * WAL files bounded without blocking active readers or writers.
     */
    private static synchronized void startWalMaintenance() {
        if (walMaintenance != null && !walMaintenance.isShutdown()) return;
        walMaintenance = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "medipharm-wal-maintenance");
            thread.setDaemon(true);
            return thread;
        });
        walMaintenance.scheduleWithFixedDelay(() -> {
            try (Connection connection = getConnection();
                 Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("PRAGMA wal_checkpoint(PASSIVE)")) {
                if (result.next() && result.getInt(1) != 0) {
                    LOGGER.fine("WAL checkpoint deferred because database connections are busy.");
                }
            } catch (SQLException failure) {
                LOGGER.log(Level.WARNING, "Periodic passive WAL checkpoint failed; SQLite will retry on a later cycle.", failure);
            }
        }, 15, 15, TimeUnit.MINUTES);
    }

    private static synchronized void stopWalMaintenance() {
        if (walMaintenance != null) {
            walMaintenance.shutdownNow();
            walMaintenance = null;
        }
    }

    /** Refuse a newer schema before running any legacy-compatible DDL. */
    private static void validateSchemaCompatibility(Connection connection) throws SQLException {
        if (!tableExists(connection, "schema_version")) return;
        try (Statement query = connection.createStatement();
             ResultSet result = query.executeQuery("SELECT COALESCE(MAX(version),0) FROM schema_version")) {
            if (result.next() && result.getInt(1) > CURRENT_SCHEMA_VERSION) {
                throw new SQLException("This MEDIPHARM database was created by a newer application version. "
                        + "Update MEDIPHARM before opening this database.");
            }
        }
    }

    /**
     * Applies numbered migrations in order. The pre-versioned schema is adopted as
     * version 1 only after the legacy-compatible startup schema work has succeeded.
     * Each forward migration and its version marker commit atomically.
     */
    private static void applySchemaMigrations(Connection connection) throws SQLException {
        try (Statement create = connection.createStatement()) {
            create.executeUpdate("CREATE TABLE IF NOT EXISTS schema_version("
                    + "version INTEGER PRIMARY KEY,applied_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
        }

        connection.setAutoCommit(false);
        try {
            int current;
            try (Statement query = connection.createStatement();
                 ResultSet result = query.executeQuery("SELECT COALESCE(MAX(version),0) FROM schema_version")) {
                current = result.next() ? result.getInt(1) : 0;
            }
            if (current == 0) {
                insertSchemaVersion(connection, 1);
                current = 1;
            }
            if (current > CURRENT_SCHEMA_VERSION) {
                throw new SQLException("This MEDIPHARM database was created by a newer application version.");
            }
            while (current < CURRENT_SCHEMA_VERSION) {
                int next = current + 1;
                applySchemaMigration(connection, next);
                insertSchemaVersion(connection, next);
                current = next;
            }
            connection.commit();
        } catch (SQLException | RuntimeException failure) {
            try { connection.rollback(); } catch (SQLException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private static void applySchemaMigration(Connection connection, int version) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            switch (version) {
                case 2 -> {
                    statement.executeUpdate("CREATE INDEX IF NOT EXISTS idx_sale_items_uncosted "
                            + "ON sale_items(unit_cost_cents) WHERE unit_cost_cents IS NULL OR unit_cost_cents<=0");
                    statement.executeUpdate("CREATE INDEX IF NOT EXISTS idx_dispensing_uncosted "
                            + "ON dispensing(unit_cost_cents) WHERE unit_cost_cents IS NULL OR unit_cost_cents<=0");
                    statement.executeUpdate("CREATE INDEX IF NOT EXISTS idx_purchases_medicine_date "
                            + "ON purchases(medicine_id,purchased_at DESC)");
                }
                default -> throw new SQLException("No MEDIPHARM database migration is registered for version " + version + ".");
            }
        }
    }

    private static void insertSchemaVersion(Connection connection, int version) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO schema_version(version,applied_at) VALUES(?,CURRENT_TIMESTAMP)")) {
            insert.setInt(1, version);
            insert.executeUpdate();
        }
    }

    /** Migrate legacy REAL values to cents and drop the old columns atomically. */
    private static void migrateAndDropLegacyMoneyColumns(Connection c) throws SQLException {
        boolean ownsTransaction = c.getAutoCommit();
        Savepoint savepoint = null;
        if (ownsTransaction) c.setAutoCommit(false);
        else savepoint = c.setSavepoint("medipharm_money_schema");
        try {
            String[][] mappings = {
                    {"medicines","price","price_cents","required"},
                    {"medicines","cost_price","cost_price_cents","required"},
                    {"dispensing","unit_price","unit_price_cents","required"},
                    {"dispensing","total","total_cents","required"},
                    {"dispensing","unit_cost","unit_cost_cents","nullable"},
                    {"purchases","unit_cost","unit_cost_cents","required"},
                    {"sales","subtotal","subtotal_cents","required"},
                    {"sales","discount","discount_cents","required"},
                    {"sales","total","total_cents","required"},
                    {"sales","amount_paid","amount_paid_cents","required"},
                    {"sales","change_due","change_due_cents","required"},
                    {"sale_items","unit_price","unit_price_cents","required"},
                    {"sale_items","line_total","line_total_cents","required"},
                    {"sale_items","unit_cost","unit_cost_cents","nullable"},
                    {"sale_payments","amount","amount_cents","required"}
            };
            for (String[] mapping : mappings)
                migrateLegacyMoneyColumn(c, mapping[0], mapping[1], mapping[2], "nullable".equals(mapping[3]));

            try (Statement s = c.createStatement()) {
                s.execute("DROP TRIGGER IF EXISTS trg_dispensing_total_insert");
                s.execute("DROP TRIGGER IF EXISTS trg_dispensing_total_update");
                s.execute("DROP TRIGGER IF EXISTS trg_sale_items_total_insert");
                s.execute("DROP TRIGGER IF EXISTS trg_sale_items_total_update");
            }
            String[][] legacyColumns = {
                    {"medicines","price"}, {"medicines","cost_price"},
                    {"dispensing","unit_price"}, {"dispensing","total"}, {"dispensing","unit_cost"},
                    {"purchases","unit_cost"}, {"sales","subtotal"}, {"sales","discount"},
                    {"sales","total"}, {"sales","amount_paid"}, {"sales","change_due"},
                    {"sale_items","unit_price"}, {"sale_items","line_total"}, {"sale_items","unit_cost"},
                    {"sale_payments","amount"}
            };
            try (Statement s = c.createStatement()) {
                for (String[] legacy : legacyColumns)
                    if (columnExists(c, legacy[0], legacy[1]))
                        s.execute("ALTER TABLE " + legacy[0] + " DROP COLUMN " + legacy[1]);
            }
            if (ownsTransaction) c.commit();
            else c.releaseSavepoint(savepoint);
        } catch (SQLException | RuntimeException failure) {
            try {
                if (ownsTransaction) c.rollback();
                else c.rollback(savepoint);
            } catch (SQLException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        } finally {
            if (ownsTransaction) {
                try { c.setAutoCommit(true); }
                catch (SQLException reset) { throw new SQLException("Could not restore database auto-commit after money schema migration.", reset); }
            }
        }
    }

    private static void migrateLegacyMoneyColumn(Connection c, String table, String legacyColumn,
                                                  String centsColumn, boolean nullable) throws SQLException {
        if (!columnExists(c, table, legacyColumn)) return;
        String condition = nullable
                ? centsColumn + " IS NULL AND " + legacyColumn + " IS NOT NULL"
                : centsColumn + "=0 AND " + legacyColumn + " IS NOT NULL AND " + legacyColumn + "<>0";
        try (Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE " + table + " SET " + centsColumn + "=CAST(ROUND("
                    + legacyColumn + "*100) AS INTEGER) WHERE " + condition);
        }
    }

    private static void createMoneyConsistencyTriggers(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("CREATE TRIGGER IF NOT EXISTS trg_dispensing_total_insert AFTER INSERT ON dispensing "
                    + "FOR EACH ROW BEGIN UPDATE dispensing SET total_cents=NEW.unit_price_cents*NEW.quantity WHERE id=NEW.id; END");
            s.execute("CREATE TRIGGER IF NOT EXISTS trg_dispensing_total_update AFTER UPDATE OF quantity,unit_price_cents ON dispensing "
                    + "FOR EACH ROW BEGIN UPDATE dispensing SET total_cents=NEW.unit_price_cents*NEW.quantity WHERE id=NEW.id; END");
            s.execute("CREATE TRIGGER IF NOT EXISTS trg_sale_items_total_insert AFTER INSERT ON sale_items "
                    + "FOR EACH ROW BEGIN UPDATE sale_items SET line_total_cents=NEW.unit_price_cents*NEW.quantity WHERE id=NEW.id; END");
            s.execute("CREATE TRIGGER IF NOT EXISTS trg_sale_items_total_update AFTER UPDATE OF quantity,unit_price_cents ON sale_items "
                    + "FOR EACH ROW BEGIN UPDATE sale_items SET line_total_cents=NEW.unit_price_cents*NEW.quantity WHERE id=NEW.id; END");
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

        boolean restartWalMaintenance = walMaintenance != null && !walMaintenance.isShutdown();
        stopWalMaintenance();
        char[] key = getEncryptionKey().clone();
        Path convertedLegacyBackup = null;
        Path temporary = null;
        Path rollback = null;
        try {
            Path restoreSource = backup;
            if (DatabaseKeyStore.isPlaintextDatabase(backup)) {
                convertedLegacyBackup = DATA_DIR.resolve("Medipharm-legacy-restore-" + UUID.randomUUID() + ".tmp");
                SqlCipherNative.exportDatabase(backup, convertedLegacyBackup, null, key);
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
            if (restartWalMaintenance) startWalMaintenance();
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
            checkpoint();
            SqlCipherNative.exportDatabase(DATABASE_FILE, target, key, key);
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
    private static String requireIdentifier(String value)throws SQLException{
        if(value==null||!value.matches("[A-Za-z_][A-Za-z0-9_]*"))
            throw new SQLException("Unsafe SQLite schema identifier rejected.");
        return value;
    }
    private static boolean columnExists(Connection c,String table,String column)throws SQLException{
        String safeTable=requireIdentifier(table),safeColumn=requireIdentifier(column);
        try(Statement s=c.createStatement();ResultSet r=s.executeQuery("PRAGMA table_info(\""+safeTable+"\")")){
            while(r.next())if(safeColumn.equalsIgnoreCase(r.getString("name")))return true;
        }
        return false;
    }
    private static void addColumnIfMissing(Connection c,String table,String column,String definition)throws SQLException{
        String safeTable=requireIdentifier(table),safeColumn=requireIdentifier(column);
        if(definition==null||!definition.matches("[A-Za-z0-9_(), ]+"))
            throw new SQLException("Unsafe SQLite column definition rejected.");
        boolean added=false;
        if(!columnExists(c,safeTable,safeColumn)){
            try(Statement s=c.createStatement()){
                s.execute("ALTER TABLE \""+safeTable+"\" ADD COLUMN \""+safeColumn+"\" "+definition);
                added=true;
            }
        }
        // SQLite rejects non-constant defaults in ALTER TABLE ADD COLUMN.
        // Backfill updated_at separately; triggers maintain it on later updates.
        if("updated_at".equalsIgnoreCase(safeColumn)&&added){
            try(Statement s=c.createStatement()){
                s.executeUpdate("UPDATE \""+safeTable+"\" SET updated_at=CURRENT_TIMESTAMP WHERE updated_at IS NULL OR updated_at=''");
            }
        }
    }
    private static void migrateLegacyMedicineTable(Connection c)throws SQLException{if(!tableExists(c,"medicine"))return;try(Statement s=c.createStatement()){s.executeUpdate("INSERT OR IGNORE INTO medicines(id,name,price_cents,stock,expiry) SELECT id,name,CAST(ROUND(COALESCE(price,0)*100) AS INTEGER),COALESCE(quantity,0),expiry_date FROM medicine");}}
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
