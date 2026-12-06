package medipharm.controllers;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import medipharm.models.User;
import medipharm.services.InventoryService;
import medipharm.util.AppLogger;

public class DashboardController {
    @FXML private StackPane centerPane;
    @FXML private Label welcomeLabel, totalDrugsLabel;
    @FXML private ImageView brandIcon;
    private User currentUser;

    @FXML public void initialize() {
        var iconUrl = getClass().getResource("/assets/medipharm-icon.png");
        if (iconUrl != null) brandIcon.setImage(new Image(iconUrl.toExternalForm(), true));
        refreshTotals();
        loadScreen("Overview.fxml");
    }
    public void setUser(User user){currentUser=user;if(welcomeLabel!=null)welcomeLabel.setText("Welcome, "+user.username+" ("+user.role+")");if(user.mustChangePassword)loadChangePasswordScreen();else loadScreen("Overview.fxml");}
    @FXML private void handleOverview(){loadScreen("Overview.fxml");}
    @FXML private void handlePOS(){loadScreen("POS.fxml");}
    @FXML private void handleInventory(){loadScreen("Inventory.fxml");}
    @FXML private void handleAlerts(){loadScreen("Alerts.fxml");}
    @FXML private void handleDispense(){if(!hasRole("ADMIN","PHARMACIST")){deny();return;}loadScreen("Dispense.fxml");}
    @FXML private void handlePurchases(){if(!hasRole("ADMIN","PHARMACIST")){deny();return;}loadScreen("Purchases.fxml");}
    @FXML private void handlePatients(){loadScreen("Patients.fxml");}
    @FXML private void handleReports(){loadScreen("Reports.fxml");}
    @FXML private void handleUsers(){if(!hasRole("ADMIN")){deny();return;}loadScreen("Users.fxml");}
    @FXML private void handleChangePassword(){loadChangePasswordScreen();}
    private boolean hasRole(String... roles){if(currentUser==null)return false;for(String role:roles)if(role.equalsIgnoreCase(currentUser.role))return true;return false;}
    private void deny(){new Alert(Alert.AlertType.WARNING,"Your account does not have permission to open this module.").showAndWait();}
    @FXML private void handleLogout(){try{FXMLLoader loader=new FXMLLoader(getClass().getResource("/views/Login.fxml"));Parent root=loader.load();javafx.stage.Stage stage=(javafx.stage.Stage)centerPane.getScene().getWindow();stage.setScene(new javafx.scene.Scene(root,900,600));stage.setTitle("Medipharm - Pharmacy Management System");currentUser=null;}catch(Exception e){AppLogger.error("Logout / return to login screen",e);new Alert(Alert.AlertType.ERROR,"Could not return to login: "+e.getMessage()).showAndWait();}}
    public void refreshTotals(){try{totalDrugsLabel.setText(String.valueOf(InventoryService.totalUnits()));}catch(Exception e){AppLogger.error("Refresh dashboard inventory totals",e);totalDrugsLabel.setText("0");}}
    private void loadChangePasswordScreen(){if(currentUser==null)return;try{FXMLLoader loader=new FXMLLoader(getClass().getResource("/views/ChangePassword.fxml"));Parent root=loader.load();ChangePasswordController controller=loader.getController();controller.setUser(currentUser,()->{currentUser.mustChangePassword=false;loadScreen("Overview.fxml");});centerPane.getChildren().setAll(root);}catch(Exception e){AppLogger.error("Dashboard navigation or page operation",e);new Alert(Alert.AlertType.ERROR,"Failed to open Change Password page.\n"+e.getMessage()).showAndWait();}}
    private void loadScreen(String file){try{FXMLLoader loader=new FXMLLoader(getClass().getResource("/views/"+file));Parent root=loader.load();Object controller=loader.getController();if(controller instanceof UserAwareController aware)aware.setUser(currentUser);centerPane.getChildren().setAll(root);refreshTotals();}catch(Exception e){AppLogger.error("Dashboard navigation or page operation",e);AppLogger.error("Dashboard page loading",e);new Alert(Alert.AlertType.ERROR,"Failed to load "+file+"\n"+e.getMessage()).showAndWait();}}
}