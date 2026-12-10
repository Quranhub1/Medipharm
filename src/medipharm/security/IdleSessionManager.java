package medipharm.security;

import javafx.animation.PauseTransition;
import javafx.collections.ListChangeListener;
import javafx.event.EventHandler;
import javafx.scene.Scene;
import javafx.scene.input.InputEvent;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Locks the authenticated desktop session after one hour without user input.
 * Monitors the primary scene and JavaFX dialog windows so activity in modal
 * workflows also resets the idle timer. All methods run on the JavaFX thread.
 */
public final class IdleSessionManager implements AutoCloseable {
    public static final java.time.Duration IDLE_TIMEOUT = java.time.Duration.ofHours(1);
    private final PauseTransition timeout = new PauseTransition(Duration.seconds(IDLE_TIMEOUT.toSeconds()));
    private final EventHandler<InputEvent> activityHandler = event -> reset();
    private final Set<Scene> monitoredScenes = Collections.newSetFromMap(new IdentityHashMap<>());
    private final ListChangeListener<Window> windowListener = change -> {
        while (change.next()) {
            if (change.wasAdded()) {
                for (Window window : change.getAddedSubList()) attach(window.getScene());
            }
            if (change.wasRemoved()) {
                for (Window window : change.getRemoved()) detach(window.getScene());
            }
        }
    };
    private Runnable onTimeout;
    private boolean closed;

    public void start(Scene target, Runnable timeoutAction) {
        if (target == null) throw new IllegalArgumentException("A scene is required for idle monitoring.");
        if (timeoutAction == null) throw new IllegalArgumentException("A session-lock action is required.");
        stopMonitoring();
        onTimeout = timeoutAction;
        closed = false;
        timeout.setOnFinished(event -> {
            if (!closed && onTimeout != null) {
                stopMonitoring();
                onTimeout.run();
            }
        });

        // Attach to every existing window, then observe dialogs/windows opened later.
        for (Window window : Window.getWindows()) attach(window.getScene());
        attach(target);
        Window.getWindows().addListener(windowListener);
        reset();
    }

    private void attach(Scene target) {
        if (target != null && monitoredScenes.add(target)) {
            target.addEventFilter(InputEvent.ANY, activityHandler);
        }
    }

    private void detach(Scene target) {
        if (target != null && monitoredScenes.remove(target)) {
            target.removeEventFilter(InputEvent.ANY, activityHandler);
        }
    }

    private void reset() {
        if (closed || onTimeout == null) return;
        timeout.playFromStart();
    }

    private void stopMonitoring() {
        timeout.stop();
        Window.getWindows().removeListener(windowListener);
        for (Scene monitored : monitoredScenes) {
            monitored.removeEventFilter(InputEvent.ANY, activityHandler);
        }
        monitoredScenes.clear();
    }

    @Override
    public void close() {
        closed = true;
        onTimeout = null;
        stopMonitoring();
    }
}
