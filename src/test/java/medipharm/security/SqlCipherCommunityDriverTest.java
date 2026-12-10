package medipharm.security;

import com.bloomberg.selekt.jdbc.driver.EncryptionKeySource;
import com.bloomberg.selekt.jdbc.driver.SelektDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class SqlCipherCommunityDriverTest {
    private static final String TEST_KEY =
            "0x0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF";
    private static final String WRONG_KEY =
            "0xFEDCBA9876543210FEDCBA9876543210FEDCBA9876543210FEDCBA9876543210";
    private static final byte[] SQLITE_HEADER = "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path temporaryDirectory;

    @Test
    void encryptsDatabaseAndRejectsIncorrectKey() throws Exception {
        Path database = temporaryDirectory.resolve("encrypted-test.db");

        SelektDataSource dataSource = open(database, TEST_KEY);
        try {
            try (Connection connection = dataSource.getConnection();
                 Statement statement = connection.createStatement()) {
                statement.executeUpdate("CREATE TABLE encryption_probe(id INTEGER PRIMARY KEY, value TEXT NOT NULL)");
                statement.executeUpdate("INSERT INTO encryption_probe(value) VALUES ('ciphertext-only-on-disk')");
            }
        } finally {
            dataSource.close();
        }

        byte[] fileHeader = new byte[SQLITE_HEADER.length];
        try (var input = Files.newInputStream(database)) {
            assertEquals(fileHeader.length, input.read(fileHeader));
        }
        assertFalse(Arrays.equals(SQLITE_HEADER, fileHeader),
                "An encrypted SQLCipher database must not expose the standard SQLite file header.");

        SelektDataSource wrongKeyDataSource = open(database, WRONG_KEY);
        try {
            assertThrows(SQLException.class, () -> {
                try (Connection connection = wrongKeyDataSource.getConnection();
                     Statement statement = connection.createStatement();
                     ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM sqlite_master")) {
                    assertTrue(result.next());
                }
            }, "Opening an encrypted database with the wrong key must fail.");
        } finally {
            wrongKeyDataSource.close();
        }

        SelektDataSource correctKeyDataSource = open(database, TEST_KEY);
        try {
            try (Connection connection = correctKeyDataSource.getConnection();
                 Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT value FROM encryption_probe WHERE id = 1")) {
                assertTrue(result.next());
                assertEquals("ciphertext-only-on-disk", result.getString(1));
                assertFalse(result.next());
                try (ResultSet version = statement.executeQuery("SELECT sqlite_version()")) {
                    assertTrue(version.next(), "The embedded SQLite engine must report its version.");
                    String sqliteVersion = version.getString(1);
                    System.out.println("Embedded SQLite engine version: " + sqliteVersion);
                    assertTrue(compareVersions(sqliteVersion, "3.54.1") >= 0,
                            "SQLCipher must bundle SQLite 3.54.1 or newer to include current security fixes.");
                }
            }
        } finally {
            correctKeyDataSource.close();
        }
    }

    private static int compareVersions(String actual, String required) {
        String[] a = actual.split("\\.");
        String[] r = required.split("\\.");
        for (int i = 0; i < Math.max(a.length, r.length); i++) {
            int av = i < a.length ? Integer.parseInt(a[i]) : 0;
            int rv = i < r.length ? Integer.parseInt(r[i]) : 0;
            if (av != rv) return Integer.compare(av, rv);
        }
        return 0;
    }

    private static SelektDataSource open(Path database, String encodedKey) throws SQLException {
        SelektDataSource dataSource = new SelektDataSource();
        dataSource.setDatabasePath(database.toAbsolutePath().toString());
        char[] key = encodedKey.toCharArray();
        try {
            dataSource.setEncryption(new EncryptionKeySource.Literal(key));
        } catch (RuntimeException failure) {
            dataSource.close();
            throw failure;
        } finally {
            Arrays.fill(key, '\0');
        }
        return dataSource;
    }
}
