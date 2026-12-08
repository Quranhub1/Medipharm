package medipharm.util;

// From Uiverse.io by satyamchaudharydev - https://uiverse.io/satyamchaudharydev/splendid-husky-54
// MIT License, Copyright (c) satyamchaudharydev (satyam)

import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.effect.DropShadow;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Reusable, delayed loading overlay for database-backed screens. Work is
 * performed away from the JavaFX Application Thread so the animation remains
 * responsive while a screen is loading.
 */
public final class DominoLoading {
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(3, runnable -> {
        Thread thread = new Thread(runnable, "medipharm-loading-worker");
        thread.setDaemon(true);
        return thread;
    });
    private static final Map<StackPane, StackPane> OVERLAYS = new WeakHashMap<>();
    private static final Map<StackPane, Integer> ACTIVE_COUNTS = new WeakHashMap<>();
    private static final Map<TableView<?>, Node> ORIGINAL_PLACEHOLDERS = new WeakHashMap<>();
    private static final Map<TableView<?>, Node> TABLE_SKELETONS = new WeakHashMap<>();
    private static final Map<TableView<?>, Integer> TABLE_LOADING_COUNTS = new WeakHashMap<>();

    private DominoLoading() { }

    public static <T> Task<T> run(Node anchor, String message, Callable<T> work,
                                  Consumer<T> onSuccess, Consumer<Throwable> onFailure) {
        boolean[] tableSkeletonShown = {false};
        Task<T> task = new Task<>() {
            @Override protected T call() throws Exception {
                return work.call();
            }
        };

        // Controllers start tasks during FXMLLoader.initialize(), before
        // DashboardController attaches the loaded view to centerPane. Resolve
        // the host after the reveal delay, when the parent chain is complete.
        StackPane[] host = new StackPane[1];
        javafx.animation.PauseTransition revealDelay =
                new javafx.animation.PauseTransition(Duration.millis(180));
        revealDelay.setOnFinished(event -> {
            if (!task.isRunning()) return;
            if (anchor instanceof TableView<?>) {
                beginTableSkeleton(anchor);
                tableSkeletonShown[0] = true;
            } else {
                host[0] = findDashboardHost(anchor);
                if (host[0] != null) {
                    ACTIVE_COUNTS.merge(host[0], 1, Integer::sum);
                    show(host[0], message);
                }
            }
        });
        revealDelay.play();

        task.setOnSucceeded(event -> {
            revealDelay.stop();
            if (tableSkeletonShown[0]) endTableSkeleton(anchor);
            if (host[0] != null) hide(host[0]);
            if (onSuccess != null) onSuccess.accept(task.getValue());
        });
        task.setOnFailed(event -> {
            revealDelay.stop();
            if (tableSkeletonShown[0]) endTableSkeleton(anchor);
            if (host[0] != null) hide(host[0]);
            if (onFailure != null) onFailure.accept(task.getException());
        });
        task.setOnCancelled(event -> {
            revealDelay.stop();
            if (tableSkeletonShown[0]) endTableSkeleton(anchor);
            if (host[0] != null) hide(host[0]);
        });
        EXECUTOR.execute(task);
        return task;
    }

    private static void beginTableSkeleton(Node anchor) {
        if (!(anchor instanceof TableView<?> table)) return;
        int active = TABLE_LOADING_COUNTS.getOrDefault(table, 0);
        TABLE_LOADING_COUNTS.put(table, active + 1);
        if (active > 0) return;

        ORIGINAL_PLACEHOLDERS.put(table, table.getPlaceholder());
        Node skeleton = TableSkeleton.create();
        TABLE_SKELETONS.put(table, skeleton);
        table.setPlaceholder(skeleton);
        TableSkeleton.start(skeleton);
    }

    private static void endTableSkeleton(Node anchor) {
        if (!(anchor instanceof TableView<?> table)) return;
        int remaining = TABLE_LOADING_COUNTS.getOrDefault(table, 1) - 1;
        if (remaining > 0) {
            TABLE_LOADING_COUNTS.put(table, remaining);
            return;
        }
        TABLE_LOADING_COUNTS.remove(table);
        Node skeleton = TABLE_SKELETONS.remove(table);
        if (skeleton != null) TableSkeleton.stop(skeleton);
        table.setPlaceholder(ORIGINAL_PLACEHOLDERS.remove(table));
    }

    private static StackPane findDashboardHost(Node anchor) {
        Parent current = anchor == null ? null : anchor.getParent();
        while (current != null) {
            if (current instanceof StackPane pane && pane.getParent() instanceof BorderPane) {
                return pane;
            }
            current = current.getParent();
        }
        return null;
    }

    private static void show(StackPane host, String message) {
        StackPane overlay = OVERLAYS.computeIfAbsent(host, DominoLoading::createOverlay);
        Label label = (Label) overlay.getProperties().get("loading-message");
        label.setText(message == null || message.isBlank() ? "Loading..." : message);
        if (!host.getChildren().contains(overlay)) host.getChildren().add(overlay);
        overlay.setVisible(true);
        overlay.setManaged(true);
        Object storedAnimations = overlay.getProperties().get("domino-animations");
        if (storedAnimations instanceof List<?> animations) {
            for (Object item : animations) if (item instanceof Timeline timeline) timeline.playFromStart();
        }
        overlay.toFront();
    }

    private static void hide(StackPane host) {
        int remaining = ACTIVE_COUNTS.getOrDefault(host, 1) - 1;
        if (remaining > 0) {
            ACTIVE_COUNTS.put(host, remaining);
            return;
        }
        ACTIVE_COUNTS.remove(host);
        StackPane overlay = OVERLAYS.get(host);
        if (overlay != null) {
            Object storedAnimations = overlay.getProperties().get("domino-animations");
            if (storedAnimations instanceof List<?> animations) {
                for (Object item : animations) if (item instanceof Timeline timeline) timeline.stop();
            }
            overlay.setVisible(false);
            overlay.setManaged(false);
            host.getChildren().remove(overlay);
        }
    }

    private static StackPane createOverlay(StackPane host) {
        StackPane overlay = new StackPane();
        overlay.setAlignment(Pos.CENTER);
        overlay.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        overlay.setStyle("-fx-background-color: rgba(15, 23, 42, 0.48);");
        overlay.setPickOnBounds(true);

        StackPane content = new StackPane();
        content.setAlignment(Pos.CENTER);
        content.setPadding(new Insets(18, 26, 18, 26));
        content.setMaxWidth(230);
        content.setStyle("-fx-background-color: rgba(15, 23, 42, 0.94);"
                + "-fx-background-radius: 14; -fx-border-radius: 14;"
                + "-fx-border-color: rgba(255,255,255,0.16); -fx-border-width: 1;");
        content.setEffect(new DropShadow(20, Color.rgb(0, 0, 0, 0.28)));

        Pane spinner = new Pane();
        spinner.setPrefSize(150, 64);
        spinner.setMinSize(150, 64);
        spinner.setMaxSize(150, 64);

        double[] left = {80, 70, 60, 50, 40, 30, 20, 10};
        double[] delays = {125, 300, 425, 540, 665, 790, 915, 0};
        List<Timeline> animations = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Rectangle bar = new Rectangle(35, 7, Color.WHITE);
            bar.setArcWidth(1);
            bar.setArcHeight(1);
            bar.setLayoutX(left[i]);
            bar.setLayoutY(28);
            bar.setEffect(new DropShadow(3, 2, 2, Color.BLACK));

            Timeline animation = new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(bar.opacityProperty(), 1),
                            new KeyValue(bar.rotateProperty(), 0)),
                    new KeyFrame(Duration.millis(500), new KeyValue(bar.opacityProperty(), 0.7)),
                    new KeyFrame(Duration.millis(750), new KeyValue(bar.rotateProperty(), 90)),
                    new KeyFrame(Duration.millis(800), new KeyValue(bar.opacityProperty(), 1)),
                    new KeyFrame(Duration.millis(1000), new KeyValue(bar.opacityProperty(), 1),
                            new KeyValue(bar.rotateProperty(), 0))
            );
            animation.setDelay(Duration.millis(delays[i]));
            animation.setCycleCount(Timeline.INDEFINITE);
            bar.getProperties().put("domino-animation", animation);
            animations.add(animation);
            spinner.getChildren().add(bar);
        }

        Label message = new Label("Loading...");
        message.setTextFill(Color.WHITE);
        message.setStyle("-fx-font-size: 12px; -fx-font-weight: bold;");
        message.setPadding(new Insets(8, 0, 0, 0));
        StackPane.setAlignment(message, Pos.BOTTOM_CENTER);
        // Keep the spinner and message grouped while retaining the original domino animation.
        javafx.scene.layout.VBox group = new javafx.scene.layout.VBox(2, spinner, message);
        group.setAlignment(Pos.CENTER);
        content.getChildren().add(group);
        overlay.getChildren().add(content);
        overlay.getProperties().put("loading-message", message);
        overlay.getProperties().put("domino-animations", animations);
        overlay.setVisible(false);
        overlay.setManaged(false);
        return overlay;
    }
}
