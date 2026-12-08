package medipharm.util;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * One application-wide notification dialog matching the MEDIPHARM feedback
 * pattern adapted from the SMIS GlobalNotificationViewport.
 *
 * Notifications are non-blocking to controller code, modal to the active
 * application window, dismissible by the close button/backdrop/OK/Escape,
 * and automatically dismissed after the same intervals used by SMIS.
 */
public final class NotificationDialog {
    private enum Kind {
        SUCCESS("Success", "Completed successfully", "✓",
                "#15803d", "#ecfdf3", "#292821", "#f5efdf"),
        ERROR("Action failed", "Action failed", "!",
                "#b91c1c", "#fef2f2", "#b91c1c", "#ffffff"),
        WARNING("Please check", "Please check", "!",
                "#b45309", "#fffbeb", "#92400e", "#ffffff"),
        INFO("Information", "Information", "i",
                "#1d4ed8", "#eff6ff", "#1d4ed8", "#ffffff");

        private final String label;
        private final String heading;
        private final String symbol;
        private final String accent;
        private final String iconBackground;
        private final String buttonBackground;
        private final String buttonForeground;

        Kind(String label, String heading, String symbol, String accent,
             String iconBackground, String buttonBackground, String buttonForeground) {
            this.label = label;
            this.heading = heading;
            this.symbol = symbol;
            this.accent = accent;
            this.iconBackground = iconBackground;
            this.buttonBackground = buttonBackground;
            this.buttonForeground = buttonForeground;
        }
    }

    private static Stage activeStage;
    private static PauseTransition activeTimeout;

    private NotificationDialog() {
    }

    public static void success(String message) {
        show(message, Kind.SUCCESS, null);
    }

    public static void success(String message, String title) {
        show(message, Kind.SUCCESS, title);
    }

    public static void error(String message) {
        show(message, Kind.ERROR, null);
    }

    public static void error(String message, String title) {
        show(message, Kind.ERROR, title);
    }

    public static void warning(String message) {
        show(message, Kind.WARNING, null);
    }

    public static void warning(String message, String title) {
        show(message, Kind.WARNING, title);
    }

    public static void info(String message) {
        show(message, Kind.INFO, null);
    }

    public static void info(String message, String title) {
        show(message, Kind.INFO, title);
    }

    private static void show(String message, Kind kind, String title) {
        if (message == null || message.isBlank()) return;
        Runnable display = () -> showOnFxThread(message.trim(), kind, title);
        if (Platform.isFxApplicationThread()) display.run();
        else Platform.runLater(display);
    }

    private static void showOnFxThread(String message, Kind kind, String title) {
        if (activeStage != null) activeStage.close();
        if (activeTimeout != null) activeTimeout.stop();

        Window owner = findOwnerWindow();
        Stage stage = new Stage(StageStyle.TRANSPARENT);
        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
            stage.setX(owner.getX());
            stage.setY(owner.getY());
            stage.setWidth(Math.max(320, owner.getWidth()));
            stage.setHeight(Math.max(240, owner.getHeight()));
        } else {
            stage.initModality(Modality.APPLICATION_MODAL);
            Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
            stage.setX(bounds.getMinX());
            stage.setY(bounds.getMinY());
            stage.setWidth(bounds.getWidth());
            stage.setHeight(bounds.getHeight());
        }

        StackPane card = new StackPane();
        card.setMaxWidth(440);
        card.setMaxHeight(Region.USE_PREF_SIZE);
        card.setStyle(
                "-fx-background-color: #ffffff;" +
                "-fx-background-radius: 12;" +
                "-fx-border-color: #e5e7eb;" +
                "-fx-border-radius: 12;" +
                "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.24), 24, 0, 0, 8);"
        );

        Label icon = new Label(kind.symbol);
        icon.setMinSize(62, 62);
        icon.setPrefSize(62, 62);
        icon.setAlignment(Pos.CENTER);
        icon.setStyle(
                "-fx-background-color: " + kind.iconBackground + ";" +
                "-fx-background-radius: 40;" +
                "-fx-text-fill: " + kind.accent + ";" +
                "-fx-font-size: 32px;" +
                "-fx-font-weight: 700;"
        );

        Label eyebrow = new Label(title == null || title.isBlank() ? kind.label : title.trim());
        eyebrow.setStyle(
                "-fx-text-fill: #6b7280;" +
                "-fx-font-size: 11px;" +
                "-fx-font-weight: 700;" +
                "-fx-letter-spacing: 1.5px;"
        );

        Label heading = new Label(title == null || title.isBlank()
                ? kind.heading
                : kind.label);
        heading.setWrapText(true);
        heading.setStyle(
                "-fx-text-fill: #111827;" +
                "-fx-font-size: 21px;" +
                "-fx-font-weight: 700;"
        );

        Label detail = new Label(message);
        detail.setWrapText(true);
        detail.setMaxWidth(360);
        detail.setAlignment(Pos.CENTER);
        detail.setStyle(
                "-fx-text-fill: #4b5563;" +
                "-fx-font-size: 14px;" +
                "-fx-line-spacing: 3px;"
        );

        Button confirm = new Button("OK, got it");
        confirm.setDefaultButton(true);
        confirm.setMinWidth(120);
        confirm.setStyle(
                "-fx-background-color: " + kind.buttonBackground + ";" +
                "-fx-text-fill: " + kind.buttonForeground + ";" +
                "-fx-font-size: 13px;" +
                "-fx-font-weight: 600;" +
                "-fx-background-radius: 7;" +
                "-fx-padding: 10px 22px;" +
                "-fx-cursor: hand;"
        );

        Button close = new Button("×");
        close.setAccessibleText("Close notification");
        close.setFocusTraversable(true);
        close.setStyle(
                "-fx-background-color: transparent;" +
                "-fx-text-fill: #6b7280;" +
                "-fx-font-size: 22px;" +
                "-fx-padding: 2px 8px;" +
                "-fx-cursor: hand;"
        );

        VBox content = new VBox(12, icon, eyebrow, heading, detail, confirm);
        content.setAlignment(Pos.CENTER);
        content.setPadding(new Insets(34, 28, 26, 28));

        StackPane.setAlignment(close, Pos.TOP_RIGHT);
        StackPane.setMargin(close, new Insets(8, 9, 0, 0));
        card.getChildren().addAll(content, close);

        StackPane backdrop = new StackPane(card);
        backdrop.setPadding(new Insets(18));
        backdrop.setStyle("-fx-background-color: rgba(15,23,42,0.48);");
        backdrop.setOnMouseClicked(event -> {
            if (event.getTarget() == backdrop) stage.close();
        });

        Scene scene = new Scene(backdrop, stage.getWidth(), stage.getHeight(), Color.TRANSPARENT);
        scene.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) stage.close();
        });
        stage.setScene(scene);
        stage.setTitle("MEDIPHARM Notification");
        stage.setOnCloseRequest(event -> {
            if (activeTimeout != null) activeTimeout.stop();
        });
        stage.setOnHidden(event -> {
            if (activeStage == stage) {
                activeStage = null;
                if (activeTimeout != null) {
                    activeTimeout.stop();
                    activeTimeout = null;
                }
            }
        });

        confirm.setOnAction(event -> stage.close());
        close.setOnAction(event -> stage.close());
        activeStage = stage;

        double seconds = kind == Kind.ERROR ? 6.5 : 3.5;
        PauseTransition timeout = new PauseTransition(Duration.seconds(seconds));
        timeout.setOnFinished(event -> stage.close());
        activeTimeout = timeout;

        stage.show();
        FadeTransition fade = new FadeTransition(Duration.millis(160), backdrop);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.play();
        timeout.play();
    }

    private static Window findOwnerWindow() {
        Window fallback = null;
        for (Window window : Window.getWindows()) {
            if (!window.isShowing()) continue;
            if (window instanceof Stage stage && stage.getStyle() == StageStyle.TRANSPARENT) continue;
            if (window.isFocused()) return window;
            fallback = window;
        }
        return fallback;
    }
}
