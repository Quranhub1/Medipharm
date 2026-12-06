package medipharm.controllers;
import javafx.fxml.FXML;import javafx.fxml.FXMLLoader;import javafx.scene.Parent;import javafx.scene.control.*;import javafx.scene.layout.StackPane;import medipharm.services.InventoryService;
public class DashboardController {
 @FXML private StackPane centerPane;@FXML private Label welcomeLabel,totalDrugsLabel;private String username;
 @FXML public void initialize(){refreshTotals();loadScreen("Overview.fxml");}
 public void setUsername(String username){this.username=username;if(welcomeLabel!=null)welcomeLabel.setText("Welcome, "+username);}
 @FXML private void handleOverview(){loadScreen("Overview.fxml");}@FXML private void handleDispense(){loadScreen("Dispense.fxml");}@FXML private void handleInventory(){loadScreen("Inventory.fxml");}@FXML private void handlePatients(){loadScreen("Patients.fxml");}@FXML private void handleReports(){loadScreen("Reports.fxml");}@FXML private void handleUsers(){loadScreen("Users.fxml");}@FXML private void handleLogout(){System.exit(0);}
 public void refreshTotals(){try{totalDrugsLabel.setText(String.valueOf(InventoryService.totalUnits()));}catch(Exception e){totalDrugsLabel.setText("0");}}
 private void loadScreen(String file){try{Parent root=FXMLLoader.load(getClass().getResource("/views/"+file));centerPane.getChildren().setAll(root);}catch(Exception e){e.printStackTrace();new Alert(Alert.AlertType.ERROR,"Failed to load "+file+"\n"+e.getMessage()).showAndWait();}}
}