package medipharm.controllers;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Button;
import javafx.concurrent.Task;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import javafx.animation.Interpolator;
import javafx.animation.RotateTransition;
import javafx.animation.Timeline;
import javafx.animation.KeyFrame;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import javafx.geometry.Pos;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.List;
import javafx.util.Duration;
import javafx.scene.transform.Rotate;
import medipharm.services.PharmacyBrandingService;
import medipharm.services.AuthService;
import medipharm.models.User;
import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import medipharm.util.LoginButtonLoader;

public class LoginController {
    @FXML private TextField usernameField;
    @FXML private PasswordField passwordField;
    @FXML private Label statusLabel;
    @FXML private Button loginButton;
    private boolean loginInProgress;
    private LoginButtonLoader loginLoader;
    @FXML private ImageView logoImage;
    @FXML private Label pharmacyNameLabel, mottoLabel;
    @FXML private Label clockLabel;
    private Timeline clockTimeline;
    @FXML private Pane watermarkPane;
    private final List<VBox> watermarkMarks = new ArrayList<>();

    @FXML
    private void initialize() {
        // Enter in the username field advances to the password field.
        usernameField.setOnAction(event -> passwordField.requestFocus());
        // Enter in the password field submits the login form exactly like clicking Login.
        passwordField.setOnAction(event -> handleLogin());
        startLoginClock();

        try {
            var branding = PharmacyBrandingService.getBranding();
            pharmacyNameLabel.setText(branding.pharmacyName());
            mottoLabel.setText(branding.motto());
            Image configuredLogo = PharmacyBrandingService.loadLogoImage();
            if (configuredLogo != null) logoImage.setImage(configuredLogo);
            else {
                var logoUrl = getClass().getResource("/assets/medipharm-logo.png");
                if (logoUrl != null) logoImage.setImage(new Image(logoUrl.toExternalForm(), true));
            }
            // Keep the primary logo, pharmacy name and motto static.
            // The repeated background watermarks carry all rotation effects.
            createRotatingWatermarks(branding.pharmacyName(), branding.motto());
        } catch (Exception e) {
            AppLogger.error("Load pharmacy branding on login screen", e);
            pharmacyNameLabel.setText("MEDIPHARM");
            mottoLabel.setText("PHARMACY MANAGEMENT SYSTEM");
        }
    }

    private void startLoginClock() {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("HH:mm:ss");
        String[] hourlyColours = {
                "#145da0", "#087f8c", "#5b5f97", "#287a55",
                "#8064a2", "#397c9d", "#687b35", "#536878"
        };
        int[] lastAppliedHour = {-1};

        Runnable updateClock = () -> {
            LocalDateTime now = LocalDateTime.now();
            clockLabel.setText(now.format(formatter));

            // Change the clock colour only when the system hour changes.
            if (now.getHour() != lastAppliedHour[0]) {
                String colour = hourlyColours[now.getHour() % hourlyColours.length];
                clockLabel.setStyle("-fx-font-family:'Segoe UI';-fx-font-size:26px;"
                        + "-fx-font-weight:bold;-fx-text-fill:" + colour + ";"
                        + "-fx-padding:4 0 4 0;");
                lastAppliedHour[0] = now.getHour();
            }
        };

        updateClock.run();
        clockTimeline = new Timeline(new KeyFrame(Duration.seconds(1), event -> updateClock.run()));
        clockTimeline.setCycleCount(Timeline.INDEFINITE);
        clockTimeline.play();
    }

    private void createRotatingWatermarks(String pharmacyName, String motto) {
        watermarkPane.getChildren().clear();
        watermarkMarks.clear();

        // A 5 x 5 field gives the login background 25 separate watermark marks.
        // Each mark has its own starting angle, spin direction and duration.
        for (int i = 0; i < 25; i++) {
            Label name = new Label(pharmacyName.toUpperCase());
            name.setStyle("-fx-font-size:15px;-fx-font-weight:900;-fx-text-fill:#145da0;");
            Label slogan = new Label(motto.toUpperCase());
            slogan.setStyle("-fx-font-size:8px;-fx-font-weight:bold;-fx-text-fill:#526174;");
            VBox mark = new VBox(2, name, slogan);
            mark.setAlignment(Pos.CENTER);
            mark.setPrefWidth(220);
            mark.setMouseTransparent(true);
            mark.setOpacity(0.105);
            mark.setRotate(new double[]{-32, 24, -18, 37, -27, 16, -40, 29, -12, 34,
                    -22, 41, -30, 19, -36, 27, -15, 33, -25, 12, -39, 21, -17, 35, -28}[i]);
            watermarkPane.getChildren().add(mark);
            watermarkMarks.add(mark);

            RotateTransition spin = new RotateTransition(Duration.seconds(17 + (i % 8) * 2.7), mark);
            spin.setAxis(Rotate.Z_AXIS);
            spin.setByAngle(i % 2 == 0 ? 360 : -360);
            spin.setInterpolator(Interpolator.LINEAR);
            spin.setCycleCount(RotateTransition.INDEFINITE);
            spin.play();
        }

        watermarkPane.widthProperty().addListener((obs, oldValue, newValue) -> layoutWatermarks());
        watermarkPane.heightProperty().addListener((obs, oldValue, newValue) -> layoutWatermarks());
        layoutWatermarks();
    }

    private void layoutWatermarks() {
        if (watermarkMarks.isEmpty()) return;
        double width = watermarkPane.getWidth();
        double height = watermarkPane.getHeight();
        if (width <= 0 || height <= 0) return;

        int columns = 5;
        int rows = 5;
        double cellWidth = width / columns;
        double cellHeight = height / rows;
        for (int i = 0; i < watermarkMarks.size(); i++) {
            int column = i % columns;
            int row = i / columns;
            VBox mark = watermarkMarks.get(i);
            mark.setLayoutX((column + 0.5) * cellWidth - 110);
            mark.setLayoutY((row + 0.5) * cellHeight - 25);
        }
    }

    private record LoginResult(User user, long lockoutSeconds) { }

    @FXML
    private void handleLogin() {
        if (loginInProgress) return;

        String username = usernameField.getText() == null ? "" : usernameField.getText().trim();
        char[] password = passwordField.getText().toCharArray();
        passwordField.clear();
        statusLabel.setText("");
        setLoginBusy(true);

        Task<LoginResult> task = new Task<>() {
            @Override
            protected LoginResult call() throws Exception {
                try {
                    User authenticated = AuthService.authenticate(username, password);
                    long lockout = authenticated == null
                            ? AuthService.getLockoutRemainingSeconds(username) : 0L;
                    return new LoginResult(authenticated, lockout);
                } finally {
                    java.util.Arrays.fill(password, '\0');
                }
            }
        };

        task.setOnSucceeded(event -> {
            setLoginBusy(false);
            LoginResult result = task.getValue();
            if (result.user() == null) {
                if (result.lockoutSeconds() > 0) {
                    long minutes = result.lockoutSeconds() / 60;
                    long seconds = result.lockoutSeconds() % 60;
                    String remaining = minutes > 0
                            ? minutes + " min " + seconds + " sec"
                            : seconds + " sec";
                    statusLabel.setText("Sign-in locked. Try again in " + remaining + ".");
                    NotificationDialog.error("This account is temporarily locked. Try again in "
                            + remaining + ".", "Account temporarily locked");
                } else {
                    statusLabel.setText("Invalid username or password.");
                    NotificationDialog.error("The username or password is incorrect.", "Sign-in failed");
                }
                return;
            }

            try {
                FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/Dashboard.fxml"));
                Parent root = loader.load();
                DashboardController controller = loader.getController();

                if (clockTimeline != null) clockTimeline.stop();
                Stage stage = (Stage) usernameField.getScene().getWindow();
                stage.setScene(new Scene(root, 1180, 760));
                stage.setMaximized(true);
                stage.setTitle(PharmacyBrandingService.getBranding().pharmacyName());
                controller.setUser(result.user());
            } catch (Exception exception) {
                AppLogger.error("Open dashboard after successful login", exception);
                statusLabel.setText("Sign-in succeeded, but the dashboard could not be opened.");
                NotificationDialog.error("MEDIPHARM could not open the dashboard. Please try again.",
                        "Dashboard unavailable");
            }
        });

        task.setOnFailed(event -> {
            setLoginBusy(false);
            AppLogger.error("Authenticate user", task.getException());
            statusLabel.setText("Sign-in is temporarily unavailable. Please try again.");
            NotificationDialog.error("MEDIPHARM could not complete sign-in. Please try again.",
                    "Sign-in unavailable");
        });

        Thread worker = new Thread(task, "medipharm-login-authentication");
        worker.setDaemon(true);
        worker.start();
    }

    private void setLoginBusy(boolean busy) {
        loginInProgress = busy;
        usernameField.setDisable(busy);
        passwordField.setDisable(busy);
        loginButton.setDisable(busy);

        if (busy) {
            loginLoader = LoginButtonLoader.create();
            loginButton.setText("Signing in...");
            loginButton.setGraphic(loginLoader.getNode());
            loginButton.setStyle("-fx-background-color:#eaf3ff;-fx-text-fill:#145da0;"
                    + "-fx-font-weight:bold;-fx-border-color:#c7ddf7;-fx-border-radius:6;"
                    + "-fx-background-radius:6;");
            loginLoader.play();
        } else {
            if (loginLoader != null) {
                loginLoader.stop();
                loginLoader = null;
            }
            loginButton.setGraphic(null);
            loginButton.setText("Login");
            loginButton.setStyle("-fx-background-color:#145da0;-fx-text-fill:white;"
                    + "-fx-font-weight:bold;");
        }
    }

    @FXML
    private void handleExit() {
        ((Stage) usernameField.getScene().getWindow()).close();
    }
}
