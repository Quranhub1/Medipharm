package medipharm.services;

import medipharm.config.Database;
import medipharm.models.User;
import medipharm.util.Money;
import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Auditable operating-expense register. All monetary values are stored as integer cents. */
public final class ExpenseService {
    private ExpenseService() {}

    public record ExpenseRecord(long id, LocalDate expenseDate, String category, String subcategory,
                                String description, String payee, String reference,
                                long amountCents, String recordedBy, String createdAt) {}

    private static final List<String> CATEGORIES = List.of(
            "Electricity bills", "URA TAX", "Staff allowances", "Staff salaries", "Rent",
            "Transport", "Maintenance", "Water bills", "Internet & telephone", "Bank charges", "Other expenses");

    public static List<String> categories() { return CATEGORIES; }

    private static void ensureSchema(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS expenses (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    expense_date TEXT NOT NULL,
                    category TEXT NOT NULL,
                    subcategory TEXT,
                    description TEXT NOT NULL,
                    payee TEXT,
                    reference TEXT,
                    amount_cents INTEGER NOT NULL CHECK(amount_cents > 0),
                    recorded_by TEXT NOT NULL,
                    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """);
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS idx_expenses_date ON expenses(expense_date)");
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS idx_expenses_category_date ON expenses(category,expense_date)");
        }
    }

    private static void requireAdministrator(User user) {
        if (user == null || user.role == null || !user.active || !user.role.equalsIgnoreCase("ADMIN")) {
            throw new SecurityException("Only an active administrator can manage pharmacy expenses.");
        }
    }

    public static long record(User user, LocalDate date, String category, String subcategory,
                              String description, String payee, String reference, String amountText)
            throws SQLException {
        requireAdministrator(user);
        if (date == null) throw new IllegalArgumentException("Select the expense payment date.");
        String safeCategory = clean(category);
        if (!CATEGORIES.contains(safeCategory)) throw new IllegalArgumentException("Select a valid expense category.");
        String safeSubcategory = clean(subcategory);
        if ("Staff allowances".equals(safeCategory)
                && !List.of("Meals", "Accommodation", "Other allowance").contains(safeSubcategory)) {
            throw new IllegalArgumentException("Select Meals, Accommodation or Other allowance.");
        }
        if ("Staff salaries".equals(safeCategory) && safeSubcategory.isBlank()) {
            throw new IllegalArgumentException("Enter the salary period or staff designation.");
        }
        String safeDescription = clean(description);
        if (safeDescription.isBlank()) throw new IllegalArgumentException("Enter an expense description.");
        long amountCents = Money.toMinorUnits(amountText);
        if (amountCents <= 0) throw new IllegalArgumentException("Expense amount must be greater than zero.");

        try (Connection connection = Database.getConnection()) {
            ensureSchema(connection);
            connection.setAutoCommit(false);
            try {
                long id;
                try (PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO expenses(expense_date,category,subcategory,description,payee,reference,amount_cents,recorded_by) VALUES(?,?,?,?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    insert.setString(1, date.toString());
                    insert.setString(2, safeCategory);
                    insert.setString(3, safeSubcategory.isBlank() ? null : safeSubcategory);
                    insert.setString(4, safeDescription);
                    insert.setString(5, clean(payee));
                    insert.setString(6, clean(reference));
                    insert.setLong(7, amountCents);
                    insert.setString(8, user.username);
                    insert.executeUpdate();
                    try (ResultSet keys = insert.getGeneratedKeys()) {
                        if (!keys.next()) throw new SQLException("The expense record ID was not returned.");
                        id = keys.getLong(1);
                    }
                }
                try (PreparedStatement audit = connection.prepareStatement(
                        "INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")) {
                    audit.setString(1, user.username);
                    audit.setString(2, "EXPENSE_RECORDED");
                    audit.setString(3, "Expense #" + id + " | " + safeCategory + " | " + date
                            + " | amount minor units=" + amountCents);
                    audit.executeUpdate();
                }
                connection.commit();
                return id;
            } catch (SQLException | RuntimeException failure) {
                connection.rollback();
                throw failure;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    public static List<ExpenseRecord> list(User user, LocalDate from, LocalDate to) throws SQLException {
        requireAdministrator(user);
        if (from == null || to == null || to.isBefore(from)) {
            throw new IllegalArgumentException("Choose a valid expense date range.");
        }
        List<ExpenseRecord> records = new ArrayList<>();
        try (Connection connection = Database.getConnection()) {
            ensureSchema(connection);
            try (PreparedStatement query = connection.prepareStatement("""
                    SELECT id,expense_date,category,COALESCE(subcategory,''),description,
                           COALESCE(payee,''),COALESCE(reference,''),amount_cents,recorded_by,
                           datetime(created_at,'localtime')
                    FROM expenses
                    WHERE date(expense_date) BETWEEN date(?) AND date(?)
                    ORDER BY date(expense_date) DESC,id DESC
                    """)) {
                query.setString(1, from.toString());
                query.setString(2, to.toString());
                try (ResultSet result = query.executeQuery()) {
                    while (result.next()) {
                        records.add(new ExpenseRecord(result.getLong(1), LocalDate.parse(result.getString(2)),
                                result.getString(3), result.getString(4), result.getString(5), result.getString(6),
                                result.getString(7), result.getLong(8), result.getString(9), result.getString(10)));
                    }
                }
            }
        }
        return List.copyOf(records);
    }

    public static long totalCents(User user, LocalDate from, LocalDate to) throws SQLException {
        requireAdministrator(user);
        if (from == null || to == null || to.isBefore(from)) {
            throw new IllegalArgumentException("Choose a valid expense date range.");
        }
        try (Connection connection = Database.getConnection()) {
            ensureSchema(connection);
            try (PreparedStatement query = connection.prepareStatement(
                    "SELECT COALESCE(SUM(amount_cents),0) FROM expenses WHERE date(expense_date) BETWEEN date(?) AND date(?)")) {
                query.setString(1, from.toString());
                query.setString(2, to.toString());
                try (ResultSet result = query.executeQuery()) {
                    return result.next() ? result.getLong(1) : 0L;
                }
            }
        }
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
