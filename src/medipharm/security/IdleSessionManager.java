package medipharm.security;

import javafx.animation.PauseTransition;
import javafx.event.EventHandler;
import javafx.scene.Scene;
import javafx.scene.input.InputEvent;
import javafx.util.Duration;

/**
 * Locks the authenticated desktop session after one hour without user input.
 * All methods must be called on the JavaFX Application Thread.
 */
public final class IdleSessionManager implements AutoCloseable {
    public static final java.time.Duration IDLE_TIMEOUT = java.time.Duration.ofHours(1);
    private final PauseTransition timeout = new PauseTransition(Duration.seconds(IDLE_TIMEOUT.toSeconds()));
    private final EventHandler<InputEvent> activityHandler = event -> reset();
    private Scene scene;
    private Runnable onTimeout;
    private boolean closed;

    public void start(Scene target, Runnable timeoutAction) {
        if (target == null) throw new IllegalArgumentException("A scene is required for idle monitoring.");
        if (timeoutAction == null) throw new IllegalArgumentException("A session-lock action is required.");
        stopMonitoring();
        scene = target;
        onTimeout = timeoutAction;
        closed = false;
        timeout.setOnFinished(event -> {
            if (!closed && onTimeout != null) {
                stopMonitoring();
                onTimeout.run();
            }
        });
        scene.addEventFilter(InputEvent.ANY, activityHandler);
        reset();
    }

    private void reset() {
        if (closed || onTimeout == null) return;
        timeout.playFromStart();
    }

    private void stopMonitoring() {
        timeout.stop();
        if (scene != null) scene.removeEventFilter(InputEvent.ANY, activityHandler);
        scene = null;
    }

    @Override
    public void close() {
        closed = true;
        onTimeout = null;
        stopMonitoring();
    }
}
