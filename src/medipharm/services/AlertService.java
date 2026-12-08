package medipharm.services;

import medipharm.config.Database;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

/** Reads live batch inventory and persists user-configurable alert preferences and acknowledgements. */
public final class AlertService {
    private AlertService() {}

    public record Settings(
        int expiryWarningDays,
        int criticalExpiryDays,
        int criticalStockUnits,
        int lowStockUnits,
        int refreshSeconds,
        boolean enableExpired,
        boolean enableExpiry,
        boolean enableLowStock,
        boolean enableOutOfStock
    ) {}

    public record AlertItem(
        String key, String type, String severity, String medicine,
        String batch, String expiry, int stock, String message,
        String acknowledgedAt, String acknowledgedBy
    ) {
        public boolean isAcknowledged() { return acknowledgedAt != null && !acknowledgedAt.isBlank(); }
        public String status() { return isAcknowledged() ? "Acknowledged by " + acknowledgedBy : "Needs attention"; }
    }

    private static final Map<String,String> DEFAULTS = Map.of(
        "expiry_warning_days", "90",
        "critical_expiry_days", "30",
        "critical_stock_units", "2",
        "low_stock_units", "10",
        "refresh_seconds", "60",
        "enable_expired", "true",
        "enable_expiry", "true",
        "enable_low_stock", "true",
        "enable_out_of_stock", "true"
    );

    private static void ensureSchema() throws SQLException {
        try (Connection c = Database.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS app_settings (setting_key TEXT PRIMARY KEY, setting_value TEXT NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS alert_acknowledgements (alert_key TEXT PRIMARY KEY, acknowledged_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP, acknowledged_by TEXT NOT NULL)");
            try (PreparedStatement p = c.prepareStatement("INSERT OR IGNORE INTO app_settings(setting_key,setting_value) VALUES(?,?)")) {
                for (var entry : DEFAULTS.entrySet()) {
                    p.setString(1, entry.getKey());
                    p.setString(2, entry.getValue());
                    p.addBatch();
                }
                p.executeBatch();
            }
        }
    }

    public static Settings getSettings() throws SQLException {
        ensureSchema();
        Map<String,String> values = new HashMap<>(DEFAULTS);
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement("SELECT setting_key,setting_value FROM app_settings");
             ResultSet r = p.executeQuery()) {
            while (r.next()) values.put(r.getString(1), r.getString(2));
        }
        return new Settings(
            integer(values, "expiry_warning_days"), integer(values, "critical_expiry_days"),
            integer(values, "critical_stock_units"), integer(values, "low_stock_units"), integer(values, "refresh_seconds"),
            bool(values, "enable_expired"), bool(values, "enable_expiry"),
            bool(values, "enable_low_stock"), bool(values, "enable_out_of_stock")
        );
    }

    public static Settings settingsFromForm(String warningDays,String criticalDays,String criticalStock,
                                            String lowStock,String refreshSeconds,boolean expiredEnabled,
                                            boolean expiryEnabled,boolean lowStockEnabled,boolean outOfStockEnabled) {
        return new Settings(parseSetting(warningDays,"Expiry warning days"),
                parseSetting(criticalDays,"Critical expiry days"),
                parseSetting(criticalStock,"Critical stock units"),
                parseSetting(lowStock,"Low-stock units"),
                parseSetting(refreshSeconds,"Refresh interval"),
                expiredEnabled,expiryEnabled,lowStockEnabled,outOfStockEnabled);
    }

    private static int parseSetting(String value,String label) {
        try{return Integer.parseInt(value==null?"":value.trim());}
        catch(NumberFormatException error){throw new IllegalArgumentException(label+" must be a whole number.");}
    }

    public static void saveSettings(Settings settings) throws SQLException {
        Objects.requireNonNull(settings, "Alert settings are required.");
        if (settings.expiryWarningDays() < 1 || settings.expiryWarningDays() > 365)
            throw new IllegalArgumentException("Expiry warning period must be between 1 and 365 days.");
        if (settings.criticalExpiryDays() < 0 || settings.criticalExpiryDays() > settings.expiryWarningDays())
            throw new IllegalArgumentException("Critical expiry days must be between 0 and the expiry warning period.");
        if (settings.criticalStockUnits() < 1 || settings.criticalStockUnits() > 100000)
            throw new IllegalArgumentException("Critical stock threshold must be between 1 and 100000 units.");
        if (settings.lowStockUnits() < 1 || settings.lowStockUnits() > 100000)
            throw new IllegalArgumentException("Low-stock threshold must be between 1 and 100000 units.");
        if (settings.refreshSeconds() < 15 || settings.refreshSeconds() > 3600)
            throw new IllegalArgumentException("Automatic refresh must be between 15 and 3600 seconds.");

        ensureSchema();
        Map<String,String> values = new LinkedHashMap<>();
        values.put("expiry_warning_days", String.valueOf(settings.expiryWarningDays()));
        values.put("critical_expiry_days", String.valueOf(settings.criticalExpiryDays()));
        values.put("critical_stock_units", String.valueOf(settings.criticalStockUnits()));
        values.put("low_stock_units", String.valueOf(settings.lowStockUnits()));
        values.put("refresh_seconds", String.valueOf(settings.refreshSeconds()));
        values.put("enable_expired", String.valueOf(settings.enableExpired()));
        values.put("enable_expiry", String.valueOf(settings.enableExpiry()));
        values.put("enable_low_stock", String.valueOf(settings.enableLowStock()));
        values.put("enable_out_of_stock", String.valueOf(settings.enableOutOfStock()));

        try (Connection c = Database.getConnection()) {
            c.setAutoCommit(false);
            try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO app_settings(setting_key,setting_value) VALUES(?,?) " +
                "ON CONFLICT(setting_key) DO UPDATE SET setting_value=excluded.setting_value")) {
                for (var entry : values.entrySet()) {
                    p.setString(1, entry.getKey());
                    p.setString(2, entry.getValue());
                    p.addBatch();
                }
                p.executeBatch();
                // The low-stock threshold is a global policy: keep every existing
                // medicine/batch row aligned with the value shown in Alert Settings.
                try (PreparedStatement update = c.prepareStatement(
                    "UPDATE medicines SET low_stock_level=? WHERE deleted_at IS NULL")) {
                    update.setInt(1, settings.lowStockUnits());
                    update.executeUpdate();
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    public static List<AlertItem> getAlerts() throws SQLException {
        Settings settings = getSettings();
        Map<String,String[]> acknowledgements = new HashMap<>();
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement("SELECT alert_key,acknowledged_at,acknowledged_by FROM alert_acknowledgements");
             ResultSet r = p.executeQuery()) {
            while (r.next()) acknowledgements.put(r.getString(1), new String[]{r.getString(2), r.getString(3)});
        }

        List<AlertItem> alerts = new ArrayList<>();
        LocalDate today = LocalDate.now();
        LocalDate warningDate = today.plusDays(settings.expiryWarningDays());
        LocalDate criticalDate = today.plusDays(settings.criticalExpiryDays());

        String sql = "SELECT id,name,strength,batch,expiry,stock,low_stock_level FROM medicines WHERE deleted_at IS NULL ORDER BY name COLLATE NOCASE,batch";
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(sql);
             ResultSet r = p.executeQuery()) {
            while (r.next()) {
                int id = r.getInt("id");
                String name = Objects.toString(r.getString("name"), "Unspecified medicine");
                String strength = Objects.toString(r.getString("strength"), "");
                String batch = Objects.toString(r.getString("batch"), "—");
                String expiry = r.getString("expiry");
                int stock = r.getInt("stock");
                int medicineLowStockLevel = r.getInt("low_stock_level");
                // Older databases may contain zero thresholds. New records and settings
                // updates persist the global value directly on each medicine/batch row.
                int effectiveLowStockLevel = medicineLowStockLevel <= 0 || medicineLowStockLevel == 10
                    ? settings.lowStockUnits() : medicineLowStockLevel;
                String displayName = strength.isBlank() ? name : name + " " + strength;

                if (expiry != null && !expiry.isBlank()) {
                    try {
                        LocalDate expiryDate = LocalDate.parse(expiry);
                        if (expiryDate.isBefore(today) && settings.enableExpired()) {
                            add(alerts, acknowledgements, id, "EXPIRED", "CRITICAL", displayName, batch, expiry, stock, "Batch expired " + Math.abs(java.time.temporal.ChronoUnit.DAYS.between(expiryDate, today)) + " day(s) ago.");
                        } else if (!expiryDate.isBefore(today) && !expiryDate.isAfter(criticalDate) && settings.enableExpiry()) {
                            add(alerts, acknowledgements, id, "CRITICAL EXPIRY", "CRITICAL", displayName, batch, expiry, stock, "Expires within " + settings.criticalExpiryDays() + " day(s). Prioritise review and quarantine where required.");
                        } else if (!expiryDate.isBefore(today) && !expiryDate.isAfter(warningDate) && settings.enableExpiry()) {
                            add(alerts, acknowledgements, id, "EXPIRING SOON", "WARNING", displayName, batch, expiry, stock, "Batch expires within " + settings.expiryWarningDays() + " day(s).");
                        }
                    } catch (DateTimeParseException ignored) {
                        // Invalid legacy expiry values are not classified as alerts; the inventory record remains visible.
                    }
                }

                if (stock <= 0 && settings.enableOutOfStock()) {
                    add(alerts, acknowledgements, id, "OUT OF STOCK", "CRITICAL", displayName, batch, expiry, stock, "No units are currently available.");
                } else if (stock > 0 && settings.enableLowStock() && stock <= settings.criticalStockUnits()) {
                    add(alerts, acknowledgements, id, "CRITICAL LOW STOCK", "CRITICAL", displayName, batch, expiry, stock, "Only " + stock + " unit(s) remain; critical threshold is " + settings.criticalStockUnits() + ".");
                } else if (stock > 0 && settings.enableLowStock() && stock <= effectiveLowStockLevel) {
                    add(alerts, acknowledgements, id, "LOW STOCK", "WARNING", displayName, batch, expiry, stock, "Stock is at or below this medicine’s low-stock threshold (" + effectiveLowStockLevel + ").");
                }
            }
        }

        alerts.sort(Comparator
            .comparingInt((AlertItem a) -> severityRank(a.severity()))
            .thenComparing(a -> a.expiry() == null ? "9999-12-31" : a.expiry())
            .thenComparing(AlertItem::medicine, String.CASE_INSENSITIVE_ORDER));
        return alerts;
    }

    public static void acknowledge(String alertKey, String username) throws SQLException {
        if (alertKey == null || alertKey.isBlank()) throw new IllegalArgumentException("Select an alert first.");
        if (username == null || username.isBlank()) throw new IllegalArgumentException("A signed-in user is required.");
        ensureSchema();
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(
                 "INSERT INTO alert_acknowledgements(alert_key,acknowledged_at,acknowledged_by) VALUES(?,CURRENT_TIMESTAMP,?) " +
                 "ON CONFLICT(alert_key) DO UPDATE SET acknowledged_at=CURRENT_TIMESTAMP,acknowledged_by=excluded.acknowledged_by")) {
            p.setString(1, alertKey);
            p.setString(2, username);
            p.executeUpdate();
        }
    }

    private static void add(List<AlertItem> out, Map<String,String[]> acknowledgements, int id,
                            String type, String severity, String medicine, String batch,
                            String expiry, int stock, String message) {
        String key = type.replace(' ', '_') + ":" + id + ":" + Objects.toString(expiry, "") + ":" + stock;
        String[] ack = acknowledgements.get(key);
        out.add(new AlertItem(key, type, severity, medicine, batch, expiry, stock, message,
            ack == null ? null : ack[0], ack == null ? null : ack[1]));
    }

    private static int severityRank(String severity) { return "CRITICAL".equals(severity) ? 0 : 1; }
    private static int integer(Map<String,String> values, String key) {
        try { return Integer.parseInt(values.get(key)); }
        catch (RuntimeException e) { return Integer.parseInt(DEFAULTS.get(key)); }
    }
    private static boolean bool(Map<String,String> values, String key) {
        return Boolean.parseBoolean(values.getOrDefault(key, DEFAULTS.get(key)));
    }
}