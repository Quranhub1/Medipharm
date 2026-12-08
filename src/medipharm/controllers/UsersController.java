package medipharm.controllers;


import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.beans.property.SimpleStringProperty;
import medipharm.database.UserDAO;
import medipharm.models.User;
import java.util.*;

public class UsersController implements UserAwareController {
    @FXML private TableView<User> usersTable;
    @FXML private TableColumn<User,String> usernameColumn,roleColumn,statusColumn;
    @FXML private TextField usernameField;
    @FXML private PasswordField passwordField,resetPasswordField;
    @FXML private ComboBox<String> roleBox;
    @FXML private Label statusLabel;
    private User user;
    @Override public void setUser(User user){this.user=user;boolean admin=user!=null&&"ADMIN".equalsIgnoreCase(user.role);usersTable.setDisable(!admin);if(!admin)statusLabel.setText("Administrator access is required.");else load();}
    @FXML public void initialize(){
        usernameColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().username));
        roleColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().role));
        statusColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().active?"ACTIVE":"INACTIVE"));
        roleBox.setItems(FXCollections.observableArrayList("CASHIER","PHARMACIST","ADMIN"));
        roleBox.setPromptText("Select access role");
        roleBox.setVisibleRowCount(3);
        roleBox.getSelectionModel().select("CASHIER");
    }
    private void requireAdmin(){if(user==null||!"ADMIN".equalsIgnoreCase(user.role))throw new SecurityException("Administrator access is required.");}
    private void load(){try{usersTable.setItems(FXCollections.observableArrayList(UserDAO.listUsers()));}catch(Exception e){ AppLogger.error("UsersController operation", e);statusLabel.setText("Could not load users: "+e.getMessage());}}
    @FXML private void handleCreate(){try{requireAdmin();UserDAO.createUser(usernameField.getText(),passwordField.getText(),roleBox.getValue(),user.username);usernameField.clear();passwordField.clear();load();statusLabel.setText("User created. They must change the initial password at login.");NotificationDialog.success("The user was created and must change the initial password at first login.", "User created");}catch(Exception e){ AppLogger.error("UsersController operation", e);statusLabel.setText("Could not create user: "+e.getMessage());NotificationDialog.error("Could not create user: "+e.getMessage(), "User creation failed");}}
    @FXML private void handleToggle(){try{requireAdmin();User selected=usersTable.getSelectionModel().getSelectedItem();if(selected==null)throw new IllegalArgumentException("Select a user.");if(selected.id==user.id)throw new IllegalArgumentException("You cannot deactivate your own account.");UserDAO.setActive(selected.id,!selected.active,user.username);load();statusLabel.setText("User status updated.");NotificationDialog.success("User status updated.", "User updated");}catch(Exception e){ AppLogger.error("UsersController operation", e);statusLabel.setText("Could not update user: "+e.getMessage());NotificationDialog.error("Could not update user: "+e.getMessage(), "User update failed");}}
    @FXML private void handleResetPassword(){try{requireAdmin();User selected=usersTable.getSelectionModel().getSelectedItem();if(selected==null)throw new IllegalArgumentException("Select a user.");UserDAO.resetPassword(selected.id,resetPasswordField.getText(),user.username);resetPasswordField.clear();statusLabel.setText("Password reset. User must change it at next login.");NotificationDialog.success("Password reset. The user must change it at next login.", "Password reset");}catch(Exception e){ AppLogger.error("UsersController operation", e);statusLabel.setText("Could not reset password: "+e.getMessage());NotificationDialog.error("Could not reset password: "+e.getMessage(), "Password reset failed");}}
}