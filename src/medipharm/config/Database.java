package medipharm.config;

import medipharm.security.PasswordHasher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

public final class Database {
    private static final Path DATA_DIR = Path.of(System.getProperty("user.home"), ".medipharm");
    private static final String URL = "jdbc:sqlite:" + DATA_DIR.resolve("Medipharm.db");

    private Database() {}

    public static Connection getConnection() throws SQLException {
        try {
            Files.createDirectories(DATA_DIR);
        } catch (IOException exception) {
            throw new SQLException("Cannot create Medipharm data directory: " + DATA_DIR, exception);
        }

        Connection connection = DriverManager.getConnection(URL);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            statement.execute("PRAGMA busy_timeout = 10000");
            statement.execute("PRAGMA journal_mode = WAL");
            statement.execute("PRAGMA synchronous = NORMAL");
        } catch (SQLException exception) {
            connection.close();
            throw exception;
        }
        return connection;
    }

    public static void initialize() throws SQLException {
        try (Connection connection = getConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS users(
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        username TEXT NOT NULL UNIQUE,
                        password_hash TEXT,
                        password_salt TEXT,
                        role TEXT NOT NULL DEFAULT 'CASHIER',
                        active INTEGER NOT NULL DEFAULT 1,
                        created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        must_change_password INTEGER NOT NULL DEFAULT 0
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS medicines(
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        name TEXT NOT NULL,
                        strength TEXT,
                        price REAL NOT NULL DEFAULT 0 CHECK(price >= 0),
                        stock INTEGER NOT NULL DEFAULT 0 CHECK(stock >= 0),
                        voucher TEXT,
                        batch TEXT,
                        expiry TEXT,
                        entry_date TEXT NOT NULL DEFAULT CURRENT_DATE,
                        low_stock_level INTEGER NOT NULL DEFAULT 10
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS patients(
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        patient_number TEXT UNIQUE,
                        full_name TEXT NOT NULL,
                        phone TEXT,
                        age INTEGER,
                        sex TEXT,
                        allergies TEXT,
                        notes TEXT,
                        created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS dispensing(
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        medicine_id INTEGER NOT NULL,
                        patient_id INTEGER,
                        quantity INTEGER NOT NULL CHECK(quantity > 0),
                        unit_price REAL NOT NULL,
                        total REAL NOT NULL,
                        dispensed_by TEXT,
                        diagnosis TEXT,
                        prescription_ref TEXT,
                        dispensed_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        FOREIGN KEY(medicine_id) REFERENCES medicines(id),
                        FOREIGN KEY(patient_id) REFERENCES patients(id)
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS suppliers(
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        name TEXT NOT NULL,
                        contact_person TEXT,
                        phone TEXT,
                        email TEXT,
                        address TEXT,
                        created_at TEXT DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS purchases(
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        supplier_id INTEGER,
                        invoice_number TEXT,
                        medicine_id INTEGER NOT NULL,
                        quantity INTEGER NOT NULL CHECK(quantity > 0),
                        unit_cost REAL NOT NULL CHECK(unit_cost >= 0),
                        purchased_at TEXT DEFAULT CURRENT_TIMESTAMP,
                        received_by TEXT,
                        FOREIGN KEY(supplier_id) REFERENCES suppliers(id),
                        FOREIGN KEY(medicine_id) REFERENCES medicines(id)
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS audit_log(
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        username TEXT,
                        action TEXT NOT NULL,
                        details TEXT,
                        created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """);

            addColumnIfMissing(connection, "users", "password_hash", "TEXT");
            addColumnIfMissing(connection, "users", "password_salt", "TEXT");
            addColumnIfMissing(connection, "users", "must_change_password", "INTEGER NOT NULL DEFAULT 1");
            addColumnIfMissing(connection, "medicines", "low_stock_level", "INTEGER NOT NULL DEFAULT 10");
            addColumnIfMissing(connection, "dispensing", "patient_id", "INTEGER REFERENCES patients(id)");
            addColumnIfMissing(connection, "dispensing", "diagnosis", "TEXT");
            addColumnIfMissing(connection, "dispensing", "prescription_ref", "TEXT");

            migrateLegacyMedicineTable(connection);
            migrateLegacyUsers(connection);
            bootstrapAdministrator(connection);
        }
    }

    private static boolean tableExists(Connection connection, String name) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?")) {
            statement.setString(1, name);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    private static boolean columnExists(Connection connection, String table, String column) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (result.next()) {
                if (column.equalsIgnoreCase(result.getString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void migrateLegacyMedicineTable(Connection connection) throws SQLException {
        if (!tableExists(connection, "medicine")) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT OR IGNORE INTO medicines(id, name, price, stock, expiry)
                    SELECT id, name, COALESCE(price, 0), COALESCE(quantity, 0), expiry_date
                    FROM medicine
                    """);
        }
    }

    private static void addColumnIfMissing(Connection connection, String table, String column, String definition)
            throws SQLException {
        if (!columnExists(connection, table, column)) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
            }
        }
    }

    private static void migrateLegacyUsers(Connection connection) throws SQLException {
        if (!columnExists(connection, "users", "password")) {
            return;
        }

        List<Integer> userIds = new ArrayList<>();
        List<String> plainPasswords = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT id, password FROM users WHERE password IS NOT NULL " +
                        "AND (password_hash IS NULL OR password_hash = '' OR password_salt IS NULL OR password_salt = '')");
             ResultSet result = query.executeQuery()) {
            while (result.next()) {
                userIds.add(result.getInt("id"));
                plainPasswords.add(result.getString("password"));
            }
        }

        for (int index = 0; index < userIds.size(); index++) {
            String salt = PasswordHasher.newSalt();
            String hash = PasswordHasher.hash(plainPasswords.get(index), salt);
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE users SET password_hash = ?, password_salt = ? WHERE id = ?")) {
                update.setString(1, hash);
                update.setString(2, salt);
                update.setInt(3, userIds.get(index));
                update.executeUpdate();
            }
        }

        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT COUNT(*) FROM users WHERE password_hash IS NULL OR password_hash = '' " +
                             "OR password_salt IS NULL OR password_salt = ''")) {
            if (result.next() && result.getInt(1) > 0) {
                throw new SQLException("Some user accounts have no usable password hash. " +
                        "The legacy password column was retained to protect account recovery.");
            }
        }

        try (Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE users DROP COLUMN password");
        }
    }

    private static void bootstrapAdministrator(Connection connection) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND active = 1");
             ResultSet result = query.executeQuery()) {
            if (result.next() && result.getInt(1) > 0) {
                return;
            }
        }

        byte[] randomBytes = new byte[18];
        new SecureRandom().nextBytes(randomBytes);
        String password = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        String salt = PasswordHasher.newSalt();

        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO users(username, password_hash, password_salt, role, active, must_change_password) " +
                        "VALUES('admin', ?, ?, 'ADMIN', 1, 1)")) {
            insert.setString(1, PasswordHasher.hash(password, salt));
            insert.setString(2, salt);
            insert.executeUpdate();
        }

        try {
            Files.writeString(
                    DATA_DIR.resolve("INITIAL_ADMIN_CREDENTIALS.txt"),
                    "Username: admin\nTemporary password: " + password +
                            "\nChange this password immediately after first login.\n",
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW
            );
        } catch (IOException exception) {
            throw new SQLException("Administrator created but credentials file could not be written in " + DATA_DIR,
                    exception);
        }
    }

    public static Path getDataDirectory() {
        return DATA_DIR;
    }
}
