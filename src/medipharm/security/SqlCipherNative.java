package medipharm.security;

import com.bloomberg.selekt.ExternalSQLiteKt;
import com.bloomberg.selekt.SQLite;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HexFormat;

/**
 * Runs SQLCipher export through one native SQLite handle.
 *
 * SQLCipher ATTACH state is native-connection scoped. This helper deliberately uses
 * sqlite3_exec for the complete ATTACH/export/DETACH script so all statements execute
 * on the same native handle rather than separate JDBC statement sessions.
 */
public final class SqlCipherNative {
    private static final int SQLITE_OPEN_READWRITE = 0x00000002;
    private static final int SQLITE_OPEN_FULLMUTEX = 0x00010000;
    private static final SQLite SQLITE = createSQLite();

    private static SQLite createSQLite() {
        try {
            SelektNativeLibraryLoader.prepare();
        } catch (SQLException failure) {
            throw new ExceptionInInitializerError(failure);
        }
        return new SQLite(ExternalSQLiteKt.externalSQLiteSingleton());
    }

    private SqlCipherNative() {}

    /**
     * Exports source into a new encrypted destination. A null source key means the source
     * is a legacy plaintext SQLite database; otherwise it is opened with the supplied raw key.
     */
    public static void exportDatabase(
            Path source,
            Path destination,
            char[] sourceKey,
            char[] targetKey
    ) throws SQLException, IOException {
        if (source == null || destination == null || targetKey == null) {
            throw new IllegalArgumentException("Source, destination, and target key are required.");
        }

        Path sourcePath = source.toAbsolutePath().normalize();
        Path targetPath = destination.toAbsolutePath().normalize();
        if (!Files.isRegularFile(sourcePath)) {
            throw new IOException("The source database does not exist: " + sourcePath);
        }
        if (Files.exists(targetPath)) {
            throw new java.nio.file.FileAlreadyExistsException(targetPath.toString());
        }
        Path parent = targetPath.getParent();
        if (parent != null) Files.createDirectories(parent);
        try {
            Files.createFile(targetPath, PosixFilePermissions.asFileAttribute(
                    java.util.EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)));
        } catch (UnsupportedOperationException unsupported) {
            Files.createFile(targetPath);
        }

        byte[] sourceKeyBytes = null;
        byte[] targetKeyBytes = null;
        long[] handle = new long[1];
        Exception failure = null;
        try {
            sourceKeyBytes = sourceKey == null ? null : decodeRawKey(sourceKey);
            targetKeyBytes = decodeRawKey(targetKey);
            SQLITE.openV2(sourcePath.toString(), SQLITE_OPEN_READWRITE | SQLITE_OPEN_FULLMUTEX, handle);
            if (handle[0] == 0L) throw new SQLException("SQLCipher could not open the source database.");

            if (sourceKeyBytes != null) SQLITE.rawKey(handle[0], sourceKeyBytes);
            SQLITE.exec(handle[0], "PRAGMA cipher_memory_security=ON; PRAGMA wal_checkpoint(TRUNCATE);");

            String escapedTarget = targetPath.toString().replace("'", "''");
            String targetHex = new String(targetKey, 2, targetKey.length - 2);
            String script = "ATTACH DATABASE '" + escapedTarget + "' AS enc KEY \"x'" + targetHex + "'\"; "
                    + "SELECT sqlcipher_export('enc','main'); "
                    + "DETACH DATABASE enc;";
            SQLITE.exec(handle[0], script);
        } catch (Exception error) {
            failure = error;
            if (error instanceof SQLException sqlError) throw sqlError;
            throw new SQLException("SQLCipher could not export the database into encrypted storage.", error);
        } finally {
            if (handle[0] != 0L) {
                try {
                    SQLITE.closeV2(handle[0]);
                } catch (Exception closeError) {
                    if (failure != null) failure.addSuppressed(closeError);
                    else if (closeError instanceof SQLException sqlError) throw sqlError;
                    else throw new SQLException("Could not close the native SQLCipher database handle.", closeError);
                }
            }
            if (sourceKeyBytes != null) Arrays.fill(sourceKeyBytes, (byte) 0);
            if (targetKeyBytes != null) Arrays.fill(targetKeyBytes, (byte) 0);
        }
    }

    private static byte[] decodeRawKey(char[] key) throws SQLException {
        if (key.length != 66 || key[0] != '0' || (key[1] != 'x' && key[1] != 'X')) {
            throw new SQLException("The SQLCipher raw key must be 0x followed by 64 hexadecimal characters.");
        }
        try {
            byte[] decoded = HexFormat.of().parseHex(new String(key, 2, key.length - 2));
            if (decoded.length != 32) {
                Arrays.fill(decoded, (byte) 0);
                throw new SQLException("The SQLCipher raw key must contain exactly 256 bits.");
            }
            return decoded;
        } catch (IllegalArgumentException malformed) {
            throw new SQLException("The SQLCipher raw key contains invalid hexadecimal characters.", malformed);
        }
    }
}
