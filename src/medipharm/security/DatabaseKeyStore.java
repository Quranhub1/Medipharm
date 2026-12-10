package medipharm.security;

import com.github.javakeyring.BackendNotSupportedException;
import com.github.javakeyring.Keyring;
import com.github.javakeyring.PasswordAccessException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HexFormat;

/**
 * Loads MEDIPHARM's 256-bit SQLCipher key from the current OS user's credential store.
 *
 * The key is generated randomly and is never written beside the database. The test-only
 * in-memory path is enabled exclusively by the Maven integration tests.
 */
public final class DatabaseKeyStore {
    private static final String SERVICE = "Joes Technologies MEDIPHARM";
    private static final String ACCOUNT = "Medipharm SQLite encryption key v1";
    private static final byte[] SQLITE_HEADER =
            "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static volatile String testKey;

    private DatabaseKeyStore() {}

    /**
     * Returns a SQLCipher raw key encoded as 0x + 64 hexadecimal characters.
     * The caller owns the returned array and must clear it when no longer needed.
     */
    public static char[] loadOrCreate(Path databaseFile) throws SQLException {
        if (databaseFile == null) throw new IllegalArgumentException("Database path is required.");
        if (Boolean.getBoolean("medipharm.testMode") && isJUnitTestRuntime()) return testKey();

        final boolean plaintextOrMissing;
        try {
            plaintextOrMissing = isPlaintextDatabase(databaseFile);
        } catch (IOException error) {
            throw new SQLException("Cannot inspect the MEDIPHARM database before loading its encryption key.", error);
        }

        try (Keyring keyring = Keyring.create()) {
            String storedKey;
            try {
                storedKey = keyring.getPassword(SERVICE, ACCOUNT);
            } catch (PasswordAccessException unavailable) {
                if (!plaintextOrMissing) {
                    throw new SQLException(
                            "The MEDIPHARM database encryption key is missing or unavailable in the operating-system credential store. "
                                    + "The encrypted database has been left untouched.", unavailable);
                }
                storedKey = null;
            }

            if (storedKey == null || storedKey.isBlank()) {
                if (!plaintextOrMissing) {
                    throw new SQLException(
                            "The MEDIPHARM database is encrypted, but its operating-system encryption key is unavailable. "
                                    + "The database has been left untouched.");
                }
                storedKey = generateHexKey();
                keyring.setPassword(SERVICE, ACCOUNT, storedKey);
                String confirmation = keyring.getPassword(SERVICE, ACCOUNT);
                if (!constantTimeEquals(storedKey, confirmation)) {
                    throw new SQLException("The operating-system credential store did not retain the MEDIPHARM database key.");
                }
            }

            validateHexKey(storedKey);
            return prefixedKey(storedKey);
        } catch (SQLException error) {
            throw error;
        } catch (BackendNotSupportedException error) {
            throw new SQLException("No supported operating-system credential store is available for MEDIPHARM.", error);
        } catch (Exception error) {
            throw new SQLException("Could not securely access the MEDIPHARM database encryption key.", error);
        }
    }

    /**
     * A standard SQLite header identifies a plaintext database. An absent or zero-byte
     * file is also eligible for first-time initialization. Unknown non-empty formats
     * are treated as encrypted/corrupt, never overwritten automatically.
     */
    public static boolean isPlaintextDatabase(Path databaseFile) throws IOException {
        if (!Files.exists(databaseFile)) return true;
        if (!Files.isRegularFile(databaseFile)) return false;
        long size = Files.size(databaseFile);
        if (size == 0) return true;
        if (size < SQLITE_HEADER.length) return false;

        byte[] header = new byte[SQLITE_HEADER.length];
        try (var input = Files.newInputStream(databaseFile)) {
            int offset = 0;
            while (offset < header.length) {
                int read = input.read(header, offset, header.length - offset);
                if (read < 0) return false;
                offset += read;
            }
            return MessageDigest.isEqual(SQLITE_HEADER, header);
        } finally {
            Arrays.fill(header, (byte) 0);
        }
    }

    private static boolean isJUnitTestRuntime() {
        try {
            Class.forName("org.junit.jupiter.api.Test", false, DatabaseKeyStore.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return false;
        }
    }

    private static char[] testKey() {
        String value = testKey;
        if (value == null) {
            synchronized (DatabaseKeyStore.class) {
                value = testKey;
                if (value == null) testKey = value = generateHexKey();
            }
        }
        return prefixedKey(value);
    }

    private static String generateHexKey() {
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        try {
            return HexFormat.of().formatHex(random);
        } finally {
            Arrays.fill(random, (byte) 0);
        }
    }

    private static void validateHexKey(String key) throws SQLException {
        if (key == null || key.length() != 64) {
            throw new SQLException("The MEDIPHARM credential-store key has an invalid length.");
        }
        byte[] decoded;
        try {
            decoded = HexFormat.of().parseHex(key);
        } catch (IllegalArgumentException malformed) {
            throw new SQLException("The MEDIPHARM credential-store key is malformed.", malformed);
        }
        try {
            if (decoded.length != 32 || Arrays.equals(decoded, new byte[32])) {
                throw new SQLException("The MEDIPHARM credential-store key is not a valid 256-bit key.");
            }
        } finally {
            Arrays.fill(decoded, (byte) 0);
        }
    }

    private static char[] prefixedKey(String hex) {
        char[] result = new char[hex.length() + 2];
        result[0] = '0';
        result[1] = 'x';
        hex.getChars(0, hex.length(), result, 2);
        return result;
    }

    private static boolean constantTimeEquals(String first, String second) {
        if (first == null || second == null) return false;
        byte[] left = first.getBytes(StandardCharsets.UTF_8);
        byte[] right = second.getBytes(StandardCharsets.UTF_8);
        try {
            return MessageDigest.isEqual(left, right);
        } finally {
            Arrays.fill(left, (byte) 0);
            Arrays.fill(right, (byte) 0);
        }
    }
}
