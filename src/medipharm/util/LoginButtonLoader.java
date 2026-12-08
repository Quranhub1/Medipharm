package medipharm.util;

// From Uiverse.io by Donewenfu - https://uiverse.io/Donewenfu/massive-badger-47
// MIT License, Copyright (c) Donewenfu

import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

/**
 * Six-bar JavaFX adaptation of the Uiverse sign-in loader. Each bar uses the
 * original 0.8 second pulse and staggered timing.
 */
public final class LoginButtonLoader {
    private final HBox node;
    private final List<Timeline> animations = new ArrayList<>();

    private LoginButtonLoader() {
        node = new HBox(5);
        node.setAlignment(Pos.CENTER);
        node.setMinHeight(32);
        node.setPrefHeight(32);
        node.setMaxHeight(32);

        for (int i = 0; i < 6; i++) {
            Rectangle bar = new Rectangle(7, 22, Color.web("#076fe5"));
            bar.setArcWidth(2);
            bar.setArcHeight(2);
            Timeline animation = new Timeline(
                    new KeyFrame(Duration.ZERO,
                            new KeyValue(bar.heightProperty(), 22),
                            new KeyValue(bar.opacityProperty(), 0.75),
                            new KeyValue(bar.translateYProperty(), 0)),
                    new KeyFrame(Duration.millis(320),
                            new KeyValue(bar.heightProperty(), 28),
                            new KeyValue(bar.opacityProperty(), 1),
                            new KeyValue(bar.translateYProperty(), -3)),
                    new KeyFrame(Duration.millis(640),
                            new KeyValue(bar.heightProperty(), 22),
                            new KeyValue(bar.opacityProperty(), 0.75),
                            new KeyValue(bar.translateYProperty(), 0)),
                    new KeyFrame(Duration.millis(800),
                            new KeyValue(bar.heightProperty(), 22),
                            new KeyValue(bar.opacityProperty(), 0.75),
                            new KeyValue(bar.translateYProperty(), 0))
            );
            animation.setDelay(Duration.millis(i * 80L));
            animation.setCycleCount(Timeline.INDEFINITE);
            animations.add(animation);
            node.getChildren().add(bar);
        }
    }

    public static LoginButtonLoader create() {
        return new LoginButtonLoader();
    }

    public Node getNode() {
        return node;
    }

    public void play() {
        animations.forEach(Timeline::playFromStart);
    }

    public void stop() {
        animations.forEach(Timeline::stop);
    }
}
