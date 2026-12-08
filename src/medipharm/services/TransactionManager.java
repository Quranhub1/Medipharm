package medipharm.services;

import medipharm.config.Database;
import java.sql.Connection;
import java.sql.SQLException;

/** Explicit unit-of-work boundary for operations that must commit or roll back together. */
public final class TransactionManager {
    private TransactionManager() {}

    @FunctionalInterface
    public interface Work<T> {
        T execute(Connection connection) throws Exception;
    }

    public static <T> T execute(Work<T> work) throws SQLException {
        if (work == null) throw new IllegalArgumentException("A transaction operation is required.");
        try (Connection connection = Database.getConnection()) {
            connection.setAutoCommit(false);
            try {
                T result = work.execute(connection);
                connection.commit();
                return result;
            } catch (Exception failure) {
                try { connection.rollback(); }
                catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
                if (failure instanceof SQLException sql) throw sql;
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw new SQLException("The database transaction failed.", failure);
            }
        }
    }

    public static void run(Work<Void> work) throws SQLException {
        execute(work);
    }
}
