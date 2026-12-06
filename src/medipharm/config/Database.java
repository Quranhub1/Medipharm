package medipharm.config;

import medipharm.security.PasswordHasher;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

public final class Database {
    private static final Path DATA_DIR = Path.of(System.getProperty("user.home"), ".medipharm");
    private static final String URL = "jdbc:sqlite:" + DATA_DIR.resolve("Medipharm.db");

    // Only these identifiers are ever concatenated into DDL; anything else is rejected.
    private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private Database() {}

    public static Connection getConnection() throws SQLException {
        try {
            Files.createDirectories(DATA_DIR);
        } catch (IOException e) {
            throw new SQLException("Cannot create Medipharm data directory: " + DATA_DIR, e);
        }
        Connection c = DriverManager.getConnection(URL);
        try (Statement s = c.createStatement()) {
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("PRAGMA busy_timeout=10000");
            s.execute("PRAGMA synchronous=NORMAL");
            // journal_mode=WAL is persistent; set it once in initialize(), not per connection.
        } catch (SQLException e) {
            c.close();
            throw e;
        }
        return c;
    }

    public static void initialize() throws SQLException {
        try (Connection c = getConnection(); Statement s = c.createStatement()) {
            // WAL mode is persistent in the DB file: set it exactly once here.
            s.execute("PRAGMA journal_mode=WAL");

            s.executeUpdate("CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY AUTOINCREMENT,username TEXT NOT NULL UNIQUE,password TEXT,password_hash TEXT,password_salt TEXT,role TEXT NOT NULL DEFAULT 'CASHIER',active INTEGER NOT NULL DEFAULT 1,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS medicines(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,strength TEXT,price INTEGER NOT NULL DEFAULT 0 CHECK(price>=0),stock INTEGER NOT NULL DEFAULT 0 CHECK(stock>=0),voucher TEXT,batch TEXT,expiry TEXT,entry_date TEXT NOT NULL DEFAULT CURRENT_DATE,low_stock_level INTEGER NOT NULL DEFAULT 10)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS patients(id INTEGER PRIMARY KEY AUTOINCREMENT,patient_number TEXT UNIQUE,full_name TEXT NOT NULL,phone TEXT,age INTEGER,sex TEXT,allergies TEXT,notes TEXT,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS dispensing(id INTEGER PRIMARY KEY AUTOINCREMENT,medicine_id INTEGER NOT NULL,patient_id INTEGER,quantity INTEGER NOT NULL CHECK(quantity>0),unit_price INTEGER NOT NULL,total INTEGER NOT NULL,dispensed_by TEXT,diagnosis TEXT,prescription_ref TEXT,dispensed_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(medicine_id) REFERENCES medicines(id),FOREIGN KEY(patient_id) REFERENCES patients(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS suppliers(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,contact_person TEXT,phone TEXT,email TEXT,address TEXT,created_at TEXT DEFAULT CURRENT_TIMESTAMP)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS purchases(id INTEGER PRIMARY KEY AUTOINCREMENT,supplier_id INTEGER,invoice_number TEXT,medicine_id INTEGER NOT NULL,quantity INTEGER NOT NULL CHECK(quantity>0),unit_cost INTEGER NOT NULL CHECK(unit_cost>=0),purchased_at TEXT DEFAULT CURRENT_TIMESTAMP,received_by TEXT,FOREIGN KEY(supplier_id) REFERENCES suppliers(id),FOREIGN KEY(medicine_id) REFERENCES medicines(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS audit_log(id INTEGER PRIMARY KEY AUTOINCREMENT,username TEXT,action TEXT NOT NULL,details TEXT,created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");

            // Indexes for the most frequent lookups/joins (SQLite otherwise full-scans).
            s.execute("CREATE INDEX IF NOT EXISTS idx_medicines_name ON medicines(name)");
            s.execute("CREATE INDEX IF NOT EXISTS idx_dispensing_medicine ON dispensing(medicine_id)");
            s.execute("CREATE INDEX IF NOT EXISTS idx_dispensing_patient ON dispensing(patient_id)");
            s.execute("CREATE INDEX IF NOT EXISTS idx_dispensing_dispensed_at ON dispensing(dispensed_at)");

            addColumnIfMissing(c, "users", "password_hash", "TEXT");
            addColumnIfMissing(c, "users", "password_salt", "TEXT");
            addColumnIfMissing(c, "medicines", "low_stock_level", "INTEGER NOT NULL DEFAULT 10");
            addColumnIfMissing(c, "dispensing", "patient_id", "INTEGER REFERENCES patients(id)");
            addColumnIfMissing(c, "dispensing", "diagnosis", "TEXT");
            addColumnIfMissing(c, "dispensing", "prescription_ref", "TEXT");

            migrateLegacyMedicineTable(c);
            migrateLegacyUsers(c);
            bootstrapAdministrator(c);

            // Keep the WAL file from growing unbounded across long-running sessions.
            checkpoint(c);
        }
    }

    /** Checkpoint and truncate the WAL file to bound its size. Safe to call at startup/shutdown. */
    public static void checkpoint() throws SQLException {
        try (Connection c = getConnection(); Statement s = c.createStatement()) {
            s.execute("PRAGMA wal_checkpoint(TRUNCATE)");
        }
    }

    private static void checkpoint(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("PRAGMA wal_checkpoint(TRUNCATE)");
        } catch (SQLException e) {
            // Non-fatal: WAL checkpoint failure must not block startup.
        }
    }

    public static Path getDataDirectory() {
        return DATA_DIR;
    }

    private static boolean tableExists(Connection c, String name) throws SQLException {
        validateIdentifier(name);
        try (PreparedStatement p = c.prepareStatement("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?")) {
            p.setString(1, name);
            try (ResultSet r = p.executeQuery()) {
                return r.next();
            }
        }
    }

    private static void migrateLegacyMedicineTable(Connection c) throws SQLException {
        if (!tableExists(c, "medicine")) return;
        try (Statement s = c.createStatement()) {
            s.executeUpdate("INSERT OR IGNORE INTO medicines(id,name,price,stock,expiry) SELECT id,name,COALESCE(price,0),COALESCE(quantity,0),expiry_date FROM medicine");
        }
    }

    private static void addColumnIfMissing(Connection c, String t, String col, String def) throws SQLException {
        validateIdentifier(t);
        validateIdentifier(col);
        boolean found = false;
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("PRAGMA table_info(" + t + ")")) {
            while (r.next()) {
                if (col.equalsIgnoreCase(r.getString("name"))) {
                    found = true;
                    break;
                }
            }
        }
        if (!found) {
            try (Statement s = c.createStatement()) {
                s.execute("ALTER TABLE " + t + " ADD COLUMN " + col + " " + def);
            }
        }
    }

    private static void validateIdentifier(String ident) {
        if (ident == null || !IDENT.matcher(ident).matches()) {
            throw new IllegalArgumentException("Unsafe SQL identifier: " + ident);
        }
    }

    private static void migrateLegacyUsers(Connection c) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("SELECT id,password FROM users WHERE password IS NOT NULL AND (password_hash IS NULL OR password_hash='')");
             ResultSet r = p.executeQuery()) {
            while (r.next()) {
                String plain = r.getString("password");
                String salt = PasswordHasher.newSalt();
                try (PreparedStatement u = c.prepareStatement("UPDATE users SET password_hash=?,password_salt=?,password='[migrated]' WHERE id=?")) {
                    u.setString(1, PasswordHasher.hash(plain, salt));
                    u.setString(2, salt);
                    u.setInt(3, r.getInt("id"));
                    u.executeUpdate();
                }
            }
        }
    }

    private static void bootstrapAdministrator(Connection c) throws SQLException {
        try (PreparedStatement q = c.prepareStatement("SELECT COUNT(*) FROM users WHERE role='ADMIN' AND active=1");
             ResultSet r = q.executeQuery()) {
            if (r.next() && r.getInt(1) > 0) return;
        }
        byte[] b = new byte[18];
        new SecureRandom().nextBytes(b);
        String password = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        String salt = PasswordHasher.newSalt();
        try (PreparedStatement p = c.prepareStatement("INSERT INTO users(username,password,password_hash,password_salt,role,active) VALUES('admin','[managed]',?,?,'ADMIN',1)")) {
            p.setString(1, PasswordHasher.hash(password, salt));
            p.setString(2, salt);
            p.executeUpdate();
        }
        try {
            Files.writeString(DATA_DIR.resolve("INITIAL_ADMIN_CREDENTIALS.txt"),
                    "Username: admin\nTemporary password: " + password + "\nChange this password immediately after first login.\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new SQLException("Administrator created but credentials file could not be written in " + DATA_DIR, e);
        }
    }
}
