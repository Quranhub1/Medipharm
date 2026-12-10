package medipharm.services;

import java.sql.SQLException;
import java.util.Objects;

/**
 * Typed application-service outcome. Existing throwing methods remain available
 * for compatibility; new controller/API boundaries should return this type so
 * validation failures are distinct from infrastructure failures.
 */
public record ServiceResult<T>(T value, ErrorKind errorKind, String message) {
    public enum ErrorKind { VALIDATION, NOT_FOUND, CONFLICT, SYSTEM }

    @FunctionalInterface
    public interface Work<T> { T execute() throws Exception; }

    public ServiceResult {
        if (errorKind == null && message != null)
            throw new IllegalArgumentException("A successful result cannot contain an error message.");
        if (errorKind != null && (message == null || message.isBlank()))
            throw new IllegalArgumentException("A failed result requires an error message.");
    }

    public static <T> ServiceResult<T> success(T value) {
        return new ServiceResult<>(value, null, null);
    }

    public static <T> ServiceResult<T> failure(ErrorKind kind, String message) {
        return new ServiceResult<>(null, Objects.requireNonNull(kind), Objects.requireNonNull(message));
    }

    public static <T> ServiceResult<T> capture(Work<T> work) {
        try {
            return success(work.execute());
        } catch (IllegalArgumentException invalid) {
            return failure(ErrorKind.VALIDATION, safeMessage(invalid));
        } catch (java.util.NoSuchElementException missing) {
            return failure(ErrorKind.NOT_FOUND, safeMessage(missing));
        } catch (IllegalStateException conflict) {
            return failure(ErrorKind.CONFLICT, safeMessage(conflict));
        } catch (SQLException databaseFailure) {
            return failure(ErrorKind.SYSTEM, "The database operation failed. Please try again.");
        } catch (Exception unexpected) {
            return failure(ErrorKind.SYSTEM, "The operation failed unexpectedly. Please try again.");
        }
    }

    public boolean isSuccess() { return errorKind == null; }

    private static String safeMessage(Exception error) {
        return error.getMessage() == null || error.getMessage().isBlank()
                ? "The requested operation could not be completed." : error.getMessage();
    }
}
