package medipharm.security;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.Locale;

/**
 * Works around Selekt's Windows classpath-resource lookup using File.separatorChar.
 * Java JAR resource names always use '/', while Selekt currently constructs resource
 * names with '\\' on Windows. Extract the bundled DLL and point Selekt at its
 * filesystem root before any Selekt class initializes the native backend.
 */
public final class SelektNativeLibraryLoader {
    private static final String LIBRARY_PATH_PROPERTY = "com.bloomberg.selekt.library_path";
    private static volatile boolean prepared;

    private SelektNativeLibraryLoader() {}

    public static synchronized void prepare() throws SQLException {
        if (prepared) return;
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!osName.startsWith("windows")) {
            prepared = true;
            return;
        }
        if (System.getProperty(LIBRARY_PATH_PROPERTY) != null) {
            prepared = true;
            return;
        }

        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String platform = switch (arch) {
            case "amd64", "x86_64" -> "windows-amd64";
            case "aarch64", "arm64" -> "windows-aarch64";
            default -> throw new SQLException("MEDIPHARM SQLCipher does not have a native Windows build for architecture: " + arch);
        };
        String resource = "/jni/" + platform + "/libselekt.dll";

        try (InputStream nativeLibrary = SelektNativeLibraryLoader.class.getResourceAsStream(resource)) {
            if (nativeLibrary == null) {
                throw new SQLException("The bundled SQLCipher Windows native library is missing: " + resource);
            }
            Path root = Files.createTempDirectory("medipharm-selekt-native-");
            Path libraryPath = root.resolve("jni").resolve(platform).resolve("libselekt.dll");
            Files.createDirectories(libraryPath.getParent());
            Files.copy(nativeLibrary, libraryPath, StandardCopyOption.REPLACE_EXISTING);
            if (Files.size(libraryPath) < 1_000_000L) {
                Files.deleteIfExists(libraryPath);
                throw new SQLException("The bundled SQLCipher Windows native library appears incomplete.");
            }
            System.setProperty(LIBRARY_PATH_PROPERTY, root.toAbsolutePath().toString());
            prepared = true;
        } catch (IOException error) {
            throw new SQLException("Could not prepare the SQLCipher Windows native library.", error);
        }
    }
}
