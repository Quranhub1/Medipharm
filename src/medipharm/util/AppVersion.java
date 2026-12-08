package medipharm.util;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** Reads the version stamped into the application during the Maven build. */
public final class AppVersion {
    private static final String VERSION = loadVersion();

    private AppVersion() {}

    public static String getVersion() {
        return VERSION;
    }

    private static String loadVersion() {
        Properties properties = new Properties();
        try (InputStream input = AppVersion.class.getResourceAsStream("/app.properties")) {
            if (input != null) {
                properties.load(input);
                return properties.getProperty("app.version", "development").trim();
            }
        } catch (IOException error) {
            AppLogger.error("Read application version metadata", error);
        }
        return "development";
    }
}
