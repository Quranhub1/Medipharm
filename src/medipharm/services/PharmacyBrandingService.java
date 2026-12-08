package medipharm.services;

import javafx.scene.image.Image;
import medipharm.config.Database;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.util.Iterator;
import java.sql.*;
import java.util.Base64;
import java.util.Objects;

/** Central source of truth for pharmacy identity, persisted in SQLite app_settings. */
public final class PharmacyBrandingService {
    private static final String DEFAULT_NAME = "MEDIPHARM";
    private static final String DEFAULT_MOTTO = "PHARMACY MANAGEMENT SYSTEM";
    private PharmacyBrandingService() {}

    public record Branding(String pharmacyName, String motto, String logoBase64) {
        public String logoDataUri() {
            if (logoBase64 == null || logoBase64.isBlank()) return "";
            try {
                byte[] bytes = Base64.getDecoder().decode(logoBase64);
                String mime = bytes.length >= 3 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xd8
                        ? "image/jpeg"
                        : bytes.length >= 6 && new String(bytes, 0, 3, java.nio.charset.StandardCharsets.US_ASCII).equals("GIF")
                        ? "image/gif"
                        : bytes.length >= 2 && bytes[0] == 'B' && bytes[1] == 'M'
                        ? "image/bmp" : "image/png";
                return "data:" + mime + ";base64," + logoBase64;
            } catch (IllegalArgumentException e) {
                return "";
            }
        }
    }

    private static void ensureSchema() throws SQLException {
        try (Connection c = Database.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS app_settings (setting_key TEXT PRIMARY KEY, setting_value TEXT NOT NULL)");
            try (PreparedStatement p = c.prepareStatement("INSERT OR IGNORE INTO app_settings(setting_key,setting_value) VALUES(?,?)")) {
                String[][] defaults = {
                    {"pharmacy_name", DEFAULT_NAME},
                    {"pharmacy_motto", DEFAULT_MOTTO},
                    {"pharmacy_logo_base64", ""}
                };
                for (String[] entry : defaults) {
                    p.setString(1, entry[0]);
                    p.setString(2, entry[1]);
                    p.addBatch();
                }
                p.executeBatch();
            }
            // Seed the existing bundled logo into SQLite once, so all subsequent
            // logo reads come from the database rather than classpath assets.
            try (PreparedStatement read = c.prepareStatement("SELECT setting_value FROM app_settings WHERE setting_key='pharmacy_logo_base64'");
                 ResultSet result = read.executeQuery()) {
                if (result.next() && (result.getString(1) == null || result.getString(1).isBlank())) {
                    try (var bundledLogo = PharmacyBrandingService.class.getResourceAsStream("/assets/medipharm-logo.png")) {
                        if (bundledLogo != null) {
                            String encoded = Base64.getEncoder().encodeToString(bundledLogo.readAllBytes());
                            try (PreparedStatement update = c.prepareStatement("UPDATE app_settings SET setting_value=? WHERE setting_key='pharmacy_logo_base64'")) {
                                update.setString(1, encoded);
                                update.executeUpdate();
                            }
                        }
                    } catch (java.io.IOException ignored) {
                        // A missing bundled logo does not prevent the application from starting.
                    }
                }
            }
        }
    }

    public static Branding getBranding() throws SQLException {
        ensureSchema();
        String name = DEFAULT_NAME, motto = DEFAULT_MOTTO, logo = "";
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement("SELECT setting_key,setting_value FROM app_settings WHERE setting_key IN ('pharmacy_name','pharmacy_motto','pharmacy_logo_base64')");
             ResultSet r = p.executeQuery()) {
            while (r.next()) {
                switch (r.getString(1)) {
                    case "pharmacy_name" -> name = r.getString(2);
                    case "pharmacy_motto" -> motto = r.getString(2);
                    case "pharmacy_logo_base64" -> logo = r.getString(2);
                }
            }
        }
        return new Branding(clean(name, DEFAULT_NAME), clean(motto, DEFAULT_MOTTO), Objects.toString(logo, ""));
    }

    /**
     * Decode an uploaded logo using installed ImageIO providers and normalize it to PNG.
     * TIFF and WebP readers are supplied by the Maven dependencies; PNG/JPEG/GIF/BMP
     * are supported by the JDK. The first frame/page is used for animated/multi-page files.
     */
    public static byte[] normalizeLogoImage(byte[] source) throws java.io.IOException {
        if (source == null || source.length == 0) {
            throw new IllegalArgumentException("Choose a non-empty image file.");
        }
        if (source.length > 5 * 1024 * 1024) {
            throw new IllegalArgumentException("Logo image must not exceed 5 MB.");
        }
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(source))) {
            if (input == null) throw new IllegalArgumentException("The selected file is not a readable image.");
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("Unsupported image format. Use PNG, JPG/JPEG, GIF, BMP, TIFF or WebP.");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 4096 || height > 4096
                        || (long) width * height > 20_000_000L) {
                    throw new IllegalArgumentException("Logo dimensions are too large. Maximum is 4096 × 4096 pixels and 20 megapixels.");
                }
                BufferedImage decoded = reader.read(0);
                if (decoded == null) throw new IllegalArgumentException("The selected file could not be decoded as an image.");
                BufferedImage normalized = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                java.awt.Graphics2D graphics = normalized.createGraphics();
                try {
                    graphics.drawImage(decoded, 0, 0, null);
                } finally {
                    graphics.dispose();
                    decoded.flush();
                }
                try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    if (!ImageIO.write(normalized, "png", output)) {
                        throw new java.io.IOException("PNG encoder is unavailable.");
                    }
                    normalized.flush();
                    return output.toByteArray();
                }
            } finally {
                reader.dispose();
            }
        }
    }

    public static void saveBranding(String name, String motto, byte[] logoBytes) throws SQLException {
        Branding current = getBranding();
        String safeName = clean(name, "");
        String safeMotto = clean(motto, "");
        if (safeName.isBlank()) throw new IllegalArgumentException("Pharmacy name is required.");
        if (safeMotto.isBlank()) throw new IllegalArgumentException("Pharmacy motto is required.");
        String logo = logoBytes == null ? current.logoBase64() : Base64.getEncoder().encodeToString(logoBytes);
        saveValues(safeName, safeMotto, logo);
    }

    public static void saveBranding(String name, String motto) throws SQLException {
        saveBranding(name, motto, null);
    }

    public static Image loadLogoImage() throws SQLException {
        Branding branding = getBranding();
        if (branding.logoBase64().isBlank()) return null;
        try {
            return new Image(new ByteArrayInputStream(Base64.getDecoder().decode(branding.logoBase64())));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static void saveValues(String name, String motto, String logo) throws SQLException {
        ensureSchema();
        try (Connection c = Database.getConnection()) {
            c.setAutoCommit(false);
            try (PreparedStatement p = c.prepareStatement("INSERT INTO app_settings(setting_key,setting_value) VALUES(?,?) ON CONFLICT(setting_key) DO UPDATE SET setting_value=excluded.setting_value")) {
                String[][] values = {{"pharmacy_name", name}, {"pharmacy_motto", motto}, {"pharmacy_logo_base64", logo}};
                for (String[] value : values) {
                    p.setString(1, value[0]);
                    p.setString(2, value[1]);
                    p.addBatch();
                }
                p.executeBatch();
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    public static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String clean(String value, String fallback) {
        return value == null ? fallback : value.trim();
    }
}
