package medipharm.controllers;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import medipharm.models.User;
import medipharm.services.AuditService;
import medipharm.util.AppLogger;

public class AuditLogController implements UserAwareController {
    @FXML private TableView<AuditService.AuditEvent> auditTable;
    @FXML private TableColumn<AuditService.AuditEvent,String> dateColumn,userColumn,actionColumn,detailsColumn;
    @FXML private Label statusLabel;
    private User user;

    @Override public void setUser(User user){
        this.user=user;
        boolean allowed=user!=null&&"ADMIN".equalsIgnoreCase(user.role);
        auditTable.setDisable(!allowed);
        if(!allowed){statusLabel.setText("Administrator access is required to view the audit trail.");return;}
        refresh();
    }

    @FXML public void initialize(){
        dateColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().timestamp()));
        userColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().username()));
        actionColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().action()));
        detailsColumn.setCellValueFactory(c->new SimpleStringProperty(c.getValue().details()));
    }

    @FXML private void handleRefresh(){refresh();}

    private void refresh(){
        if(user==null||!"ADMIN".equalsIgnoreCase(user.role))return;
        try{
            auditTable.setItems(FXCollections.observableArrayList(AuditService.recent(500)));
            statusLabel.setText(AuditService.count()+" total audit event(s). Showing the latest 500.");
        }catch(Exception e){
            AppLogger.error("Load audit log",e);
            statusLabel.setText("The audit trail is temporarily unavailable.");
        }
    }
}
