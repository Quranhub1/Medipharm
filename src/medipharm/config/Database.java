package medipharm.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

public final class Database {
    private static final Path DATA_DIR = Paths.get("data");
    private static final String URL = "jdbc:sqlite:data/Medipharm.db";

    private Database() {}

    public static Connection getConnection() throws SQLException {
        try { Files.createDirectories(DATA_DIR); } catch (IOException e) {
            throw new SQLException("Unable to create database directory", e);
        }
        Connection connection = DriverManager.getConnection(URL);
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
            st.execute("PRAGMA busy_timeout = 5000");
        }
        return connection;
    }

    public static void initialize() throws SQLException {
        try (Connection c = getConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS users (id INTEGER PRIMARY KEY AUTOINCREMENT, username TEXT NOT NULL UNIQUE, password TEXT NOT NULL, role TEXT NOT NULL DEFAULT 'CASHIER', active INTEGER NOT NULL DEFAULT 1)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS medicines (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, strength TEXT, price REAL NOT NULL DEFAULT 0, stock INTEGER NOT NULL DEFAULT 0, voucher TEXT, batch TEXT, expiry TEXT, entry_date TEXT NOT NULL DEFAULT CURRENT_DATE)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS dispensing (id INTEGER PRIMARY KEY AUTOINCREMENT, medicine_id INTEGER NOT NULL, quantity INTEGER NOT NULL, unit_price REAL NOT NULL, total REAL NOT NULL, dispensed_by TEXT, dispensed_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(medicine_id) REFERENCES medicines(id))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS audit_log (id INTEGER PRIMARY KEY AUTOINCREMENT, username TEXT, action TEXT NOT NULL, details TEXT, created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            st.executeUpdate("INSERT OR IGNORE INTO users(username,password,role) VALUES ('admin','admin123','ADMIN')");
        }
    }
}
