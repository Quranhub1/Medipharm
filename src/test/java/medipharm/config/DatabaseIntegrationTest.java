package medipharm.config;

import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.file.*;
import java.sql.*;
import java.util.Locale;
import java.util.stream.Stream;

class DatabaseIntegrationTest {
    private static Path tempDir;

    static {
        try {
            tempDir = Files.createTempDirectory("medipharm-integration-");
            System.setProperty("medipharm.dataDir", tempDir.toString());
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @AfterAll
    static void cleanup() throws IOException {
        if (tempDir != null) {
            try (Stream<Path> paths = Files.walk(tempDir)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                });
            }
        }
        // Also clean the default runtime location in case Database was already loaded elsewhere
        Path defaultDb = Path.of(System.getProperty("user.home"), ".medipharm", "Medipharm.db");
        Files.deleteIfExists(defaultDb);
        Files.deleteIfExists(defaultDb.resolveSibling(defaultDb.getFileName() + "-wal"));
        Files.deleteIfExists(defaultDb.resolveSibling(defaultDb.getFileName() + "-shm"));
    }

    @BeforeEach
    void freshDb() throws SQLException {
        Path db = tempDir.resolve("Medipharm.db");
        Files.deleteIfExists(db);
        Files.deleteIfExists(db.resolveSibling(db.getFileName() + "-wal"));
        Files.deleteIfExists(db.resolveSibling(db.getFileName() + "-shm"));
        Database.initialize();
    }

    @Test
    void schemaVersionTableIsCreatedAndRecorded() throws SQLException {
        try (Connection c = Database.getConnection();
             Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT version FROM schema_version")) {
            assertTrue(r.next(), "schema_version table should contain a row");
            assertEquals(2, r.getInt("version"), "Schema version should match SCHEMA_VERSION constant");
        }
    }

    @Test
    void walModeIsEnabled() throws SQLException {
        try (Connection c = Database.getConnection();
             Statement s = c.createStatement();
             ResultSet r = s.executeQuery("PRAGMA journal_mode")) {
            assertTrue(r.next());
            assertEquals("wal", r.getString(1).toLowerCase(Locale.ROOT));
        }
    }

    @Test
    void foreignKeysAreEnforced() throws SQLException {
        assertThrows(SQLException.class, () -> {
            try (Connection c = Database.getConnection();
                 PreparedStatement p = c.prepareStatement(
                     "INSERT INTO sales(receipt_no,cashier_user_id,cashier_username,subtotal,discount,total,amount_paid,change_due,payment_method,status,subtotal_cents,discount_cents,total_cents,amount_paid_cents,change_due_cents) " +
                     "VALUES('R1',99999,'x',0,0,0,0,0,'cash','COMPLETED',0,0,0,0,0)")) {
                p.executeUpdate();
            }
        });
    }

    @Test
    void coreTablesExistAfterInitialize() throws SQLException {
        String[] expected = {"users","medicines","patients","dispensing","suppliers","purchases",
                "audit_log","login_attempts","password_history","sales","sale_items","sale_payments","schema_version"};
        try (Connection c = Database.getConnection();
             Statement s = c.createStatement()) {
            for (String table : expected) {
                try (ResultSet r = s.executeQuery(
                        "SELECT 1 FROM sqlite_master WHERE type='table' AND name='" + table + "'")) {
                    assertTrue(r.next(), "Table " + table + " should exist after initialize");
                }
            }
        }
    }
}
