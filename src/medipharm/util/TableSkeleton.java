package medipharm.util;

import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

/** YouTube-style animated skeleton rows for empty tables during async loading. */
public final class TableSkeleton {
    private TableSkeleton() { }

    public static VBox create() {
        VBox skeleton = new VBox(15);
        skeleton.setAlignment(Pos.TOP_LEFT);
        skeleton.setPadding(new Insets(18, 16, 18, 16));
        skeleton.setMaxWidth(Double.MAX_VALUE);
        skeleton.setStyle("-fx-background-color: transparent;");

        double[][] widths = {
                {0.20, 0.14, 0.16, 0.12, 0.13, 0.10},
                {0.17, 0.18, 0.13, 0.15, 0.11, 0.12},
                {0.22, 0.12, 0.15, 0.11, 0.16, 0.09},
                {0.18, 0.16, 0.14, 0.13, 0.12, 0.11},
                {0.21, 0.13, 0.17, 0.10, 0.14, 0.12},
                {0.16, 0.19, 0.12, 0.14, 0.13, 0.10}
        };
        List<Timeline> animations = new ArrayList<>();

        for (int row = 0; row < widths.length; row++) {
            HBox line = new HBox(14);
            line.setAlignment(Pos.CENTER_LEFT);
            line.setMinHeight(17);
            line.setPrefHeight(17);
            for (int col = 0; col < widths[row].length; col++) {
                Rectangle block = new Rectangle(100 * widths[row][col], 10);
                block.setArcWidth(8);
                block.setArcHeight(8);
                block.setFill(Color.web("#e2e8f0"));
                HBox.setHgrow(block, Priority.NEVER);
                line.getChildren().add(block);

                Timeline shimmer = new Timeline(
                        new KeyFrame(Duration.ZERO, new KeyValue(block.opacityProperty(), 0.42)),
                        new KeyFrame(Duration.millis(550), new KeyValue(block.opacityProperty(), 0.95)),
                        new KeyFrame(Duration.millis(1100), new KeyValue(block.opacityProperty(), 0.42))
                );
                shimmer.setDelay(Duration.millis((row * 6L + col) * 35L));
                shimmer.setCycleCount(Timeline.INDEFINITE);
                animations.add(shimmer);
            }
            skeleton.getChildren().add(line);
        }

        skeleton.getProperties().put("table-skeleton-animations", animations);
        return skeleton;
    }

    public static void start(Node node) {
        Object value = node.getProperties().get("table-skeleton-animations");
        if (value instanceof List<?> animations) {
            for (Object item : animations) if (item instanceof Timeline timeline) timeline.playFromStart();
        }
    }

    public static void stop(Node node) {
        Object value = node.getProperties().get("table-skeleton-animations");
        if (value instanceof List<?> animations) {
            for (Object item : animations) if (item instanceof Timeline timeline) timeline.stop();
        }
    }
}
