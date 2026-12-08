package medipharm.util;

import medipharm.config.Database;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Local diagnostic logging for the desktop application. */
public final class AppLogger {
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final Logger LOGGER = Logger.getLogger("medipharm");
    private static volatile boolean fileLoggingReady;

    private AppLogger() {}

    private static synchronized void initializeFileLogging() {
        if (fileLoggingReady) return;
        try {
            Path directory = Database.getDataDirectory().resolve("logs");
            Files.createDirectories(directory);
            FileHandler handler = new FileHandler(directory.resolve("medipharm-%g.log").toString(),
                    5 * 1024 * 1024, 5, true);
            handler.setFormatter(new SimpleFormatter());
            LOGGER.addHandler(handler);
            LOGGER.setUseParentHandlers(false);
            fileLoggingReady = true;
        } catch (IOException | SecurityException error) {
            System.err.println("[MEDIPHARM] File logging could not be initialized: " + error.getClass().getSimpleName());
        }
    }

    public static void error(String operation, Throwable error) {
        Throwable failure = error == null
                ? new IllegalStateException("Unknown error (no exception details supplied).")
                : error;
        String action = operation == null || operation.isBlank() ? "Unspecified operation" : operation;
        initializeFileLogging();
        if (fileLoggingReady) LOGGER.log(Level.SEVERE, action, failure);

        synchronized (System.err) {
            System.err.println();
            System.err.println("============================================================");
            System.err.println("[MEDIPHARM ERROR] " + LocalDateTime.now().format(TIMESTAMP));
            System.err.println("[OPERATION] " + action);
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
                (thread, throwable) -> AppLogger.error("Uncaught exception on thread " + thread.getName(), throwable));
        Thread.currentThread().setUncaughtExceptionHandler(
                (thread, throwable) -> AppLogger.error("Uncaught exception on thread " + thread.getName(), throwable));
    }
}
