package medipharm.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Writes application failures to stderr so they are visible in the PowerShell
 * window that launched MEDIPHARM. Stack traces are deliberately not hidden
 * behind JavaFX dialogs.
 */
public final class AppLogger {
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private AppLogger() {}

    public static void error(String operation, Throwable error) {
        Throwable failure = error == null
                ? new IllegalStateException("Unknown error (no exception details supplied).")
                : error;

        synchronized (System.err) {
            System.err.println();
            System.err.println("============================================================");
            System.err.println("[MEDIPHARM ERROR] " + LocalDateTime.now().format(TIMESTAMP));
            System.err.println("[OPERATION] " + (operation == null || operation.isBlank()
                    ? "Unspecified operation" : operation));
            System.err.println("[THREAD] " + Thread.currentThread().getName());
            System.err.println("[EXCEPTION] " + failure.getClass().getName()
                    + (failure.getMessage() == null ? "" : ": " + failure.getMessage()));
            System.err.println("[STACK TRACE]");
            failure.printStackTrace(System.err);
            System.err.println("============================================================");
            System.err.flush();
        }
    }

    public static void installUncaughtExceptionHandlers() {
        Thread.setDefaultUncaughtExceptionHandler(
                (thread, throwable) -> AppLogger.error("Uncaught exception on thread "
                        + thread.getName(), throwable));
        Thread.currentThread().setUncaughtExceptionHandler(
                (thread, throwable) -> AppLogger.error("Uncaught exception on thread "
                        + thread.getName(), throwable));
    }
}
