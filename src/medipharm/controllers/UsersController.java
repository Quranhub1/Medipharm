package medipharm.controllers;

import medipharm.util.AppLogger;
import medipharm.util.NotificationDialog;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.beans.property.SimpleStringProperty;
import medipharm.services.UserService;
import medipharm.models.User;
import java.util.Arrays;

public class UsersController implements UserAwareController {
    @FXML private TableView<User> usersTable;
    @FXML private TableColumn<User,String> usernameColumn,roleColumn,statusColumn;
    @FXML private TextField usernameField;
    @FXML private PasswordField passwordField,resetPasswordField;
    @FXML private ComboBox<String> roleBox;
    @FXML private Label statusLabel;
    private User user;

    @Override public void setUser(User user) {
        this.user=user;
        boolean admin=user!=null&&"ADMIN".equalsIgnoreCase(user.role);
        usersTable.setDisable(!admin);
        if(!admin) statusLabel.setText("Administrator access is required."); else load();
    }

    @FXML public void initialize() {
        usernameColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().username));
        roleColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().role));
        statusColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().active?"ACTIVE":"INACTIVE"));
        roleBox.setItems(FXCollections.observableArrayList("CASHIER","PHARMACIST","ADMIN"));
        roleBox.setPromptText("Select access role");
        roleBox.setVisibleRowCount(3);
        roleBox.getSelectionModel().select("CASHIER");
    }

    private void requireAdmin() {
        if(user==null||!"ADMIN".equalsIgnoreCase(user.role))
            throw new SecurityException("Administrator access is required.");
    }

    private void load() {
        try { usersTable.setItems(FXCollections.observableArrayList(UserService.users())); }
        catch(Exception e) {
            AppLogger.error("Load users",e);
            statusLabel.setText("Could not load user accounts. Please refresh and try again.");
        }
    }

    @FXML private void handleCreate() {
        char[] password=passwordField.getText().toCharArray();
        passwordField.clear();
        try {
            requireAdmin();
            UserService.create(usernameField.getText(),password,roleBox.getValue(),user.username);
            usernameField.clear();
            load();
            statusLabel.setText("User created. They must change the initial password at login.");
            NotificationDialog.success("The user was created and must change the initial password at first login.","User created");
        } catch(IllegalArgumentException|SecurityException e) {
            statusLabel.setText(e.getMessage());
            NotificationDialog.warning(e.getMessage(),"Check user details");
        } catch(Exception e) {
            AppLogger.error("Create user",e);
            statusLabel.setText("Could not create the user. Check the details and try again.");
            NotificationDialog.error("Could not create the user. Please try again.","User creation failed");
        } finally { Arrays.fill(password,'\0'); passwordField.clear(); }
    }

    @FXML private void handleToggle() {
        try {
            requireAdmin();
            User selected=usersTable.getSelectionModel().getSelectedItem();
            if(selected==null) throw new IllegalArgumentException("Select a user.");
            if(selected.id==user.id) throw new IllegalArgumentException("You cannot deactivate your own account.");
            UserService.setActive(selected.id,!selected.active,user.username);
            load();
            statusLabel.setText("User status updated.");
            NotificationDialog.success("User status updated.","User updated");
        } catch(IllegalArgumentException|SecurityException e) {
            statusLabel.setText(e.getMessage());
            NotificationDialog.warning(e.getMessage(),"Check user selection");
        } catch(Exception e) {
            AppLogger.error("Update user status",e);
            statusLabel.setText("Could not update the user account. Please try again.");
            NotificationDialog.error("Could not update the user account.","User update failed");
        }
    }

    @FXML private void handleResetPassword() {
        char[] password=resetPasswordField.getText().toCharArray();
        resetPasswordField.clear();
        try {
            requireAdmin();
            User selected=usersTable.getSelectionModel().getSelectedItem();
            if(selected==null) throw new IllegalArgumentException("Select a user.");
            UserService.resetPassword(selected.id,password,user.username);
            statusLabel.setText("Password reset. User must change it at next login.");
            NotificationDialog.success("Password reset. The user must change it at next login.","Password reset");
        } catch(IllegalArgumentException|SecurityException e) {
            statusLabel.setText(e.getMessage());
            NotificationDialog.warning(e.getMessage(),"Check password reset");
        } catch(Exception e) {
            AppLogger.error("Reset user password",e);
            statusLabel.setText("Could not reset the password. Please try again.");
            NotificationDialog.error("Could not reset the password.","Password reset failed");
        } finally { Arrays.fill(password,'\0'); resetPasswordField.clear(); }
    }
}
