package medipharm.controllers;
import javafx.fxml.FXML; import javafx.fxml.FXMLLoader; import javafx.scene.Parent; import javafx.scene.Scene; import javafx.scene.control.*; import javafx.stage.Stage; import medipharm.database.UserDAO; import medipharm.models.User;
public class LoginController {
 @FXML private TextField usernameField; @FXML private PasswordField passwordField; @FXML private Label statusLabel;
 @FXML private void handleLogin(){ try{ User u=UserDAO.authenticate(usernameField.getText().trim(),passwordField.getText()); if(u==null){statusLabel.setText("Invalid username or password");return;} FXMLLoader l=new FXMLLoader(getClass().getResource("/views/Dashboard.fxml")); Parent root=l.load(); DashboardController c=l.getController(); c.setUsername(u.username); Stage s=(Stage)usernameField.getScene().getWindow(); s.setScene(new Scene(root,1100,700)); s.setTitle("Medipharm - Dashboard"); }catch(Exception e){e.printStackTrace();statusLabel.setText("Login error: "+e.getMessage());} }
 @FXML private void handleExit(){((Stage)usernameField.getScene().getWindow()).close();}
}
