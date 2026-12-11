package medipharm.controllers;

import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import medipharm.models.User;
import medipharm.services.ExpenseService;
import medipharm.util.AppLogger;
import medipharm.util.Money;
import medipharm.util.NotificationDialog;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

public class ExpensesController implements UserAwareController {
    @FXML private DatePicker expenseDatePicker, fromDatePicker, toDatePicker;
    @FXML private ComboBox<String> categoryCombo, subcategoryCombo;
    @FXML private TextField descriptionField, payeeField, referenceField, amountField;
    @FXML private Label statusLabel, totalLabel;
    @FXML private Button recordButton;
    @FXML private TableView<ExpenseService.ExpenseRecord> expensesTable;
    @FXML private TableColumn<ExpenseService.ExpenseRecord,String> dateColumn,categoryColumn,subcategoryColumn,descriptionColumn,payeeColumn,referenceColumn,recordedByColumn;
    @FXML private TableColumn<ExpenseService.ExpenseRecord,Number> amountColumn;
    private User user;

    @Override public void setUser(User user) {
        this.user = user;
        boolean allowed = user != null && user.active && "ADMIN".equalsIgnoreCase(user.role);
        recordButton.setDisable(!allowed);
        if (!allowed) statusLabel.setText("Expense management is restricted to active administrators.");
        else refresh();
    }

    @FXML public void initialize() {
        LocalDate today = LocalDate.now();
        expenseDatePicker.setValue(today);
        fromDatePicker.setValue(today.withDayOfMonth(1));
        toDatePicker.setValue(today);
        categoryCombo.setItems(FXCollections.observableArrayList(ExpenseService.categories()));
        categoryCombo.valueProperty().addListener((observable, oldValue, newValue) -> updateSubcategories(newValue));
        dateColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().expenseDate().toString()));
        categoryColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().category()));
        subcategoryColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().subcategory()));
        descriptionColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().description()));
        payeeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().payee()));
        referenceColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().reference()));
        recordedByColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().recordedBy()));
        amountColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(Money.fromMinorUnits(c.getValue().amountCents())));
        amountColumn.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(Number value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty || value == null ? null : String.format(Locale.ROOT, "%,.2f", value.doubleValue()));
            }
        });
        updateSubcategories(null);
    }

    private void updateSubcategories(String category) {
        List<String> options = switch (category == null ? "" : category) {
            case "Staff allowances" -> List.of("Meals", "Accommodation", "Other allowance");
            case "Staff salaries" -> List.of("Monthly salary", "Salary advance", "Other salary payment");
            case "URA TAX" -> List.of("PAYE", "VAT", "Income tax", "Withholding tax", "Other URA payment");
            default -> List.of();
        };
        subcategoryCombo.setItems(FXCollections.observableArrayList(options));
        subcategoryCombo.setDisable(options.isEmpty());
        if (options.isEmpty()) subcategoryCombo.setValue(null);
        else subcategoryCombo.getSelectionModel().selectFirst();
    }

    @FXML private void handleRecord() {
        try {
            long id = ExpenseService.record(user, expenseDatePicker.getValue(), categoryCombo.getValue(),
                    subcategoryCombo.getValue(), descriptionField.getText(), payeeField.getText(),
                    referenceField.getText(), amountField.getText());
            statusLabel.setText("Expense #" + id + " recorded and added to the audit log.");
            descriptionField.clear(); payeeField.clear(); referenceField.clear(); amountField.clear();
            refresh();
            NotificationDialog.success("Expense #" + id + " was recorded successfully.", "Expense recorded");
        } catch (IllegalArgumentException | SecurityException error) {
            statusLabel.setText(error.getMessage());
            NotificationDialog.warning(error.getMessage(), "Check expense details");
        } catch (Exception error) {
            AppLogger.error("Record pharmacy expense", error);
            statusLabel.setText("The expense could not be recorded. Check the details and try again.");
            NotificationDialog.error("The expense could not be recorded. Check the details and try again.", "Expense recording failed");
        }
    }

    @FXML private void handleRefresh() { refresh(); }

    private void refresh() {
        if (user == null || !user.active || !"ADMIN".equalsIgnoreCase(user.role)) return;
        try {
            LocalDate from = fromDatePicker.getValue(), to = toDatePicker.getValue();
            List<ExpenseService.ExpenseRecord> records = ExpenseService.list(user, from, to);
            long total = ExpenseService.totalCents(user, from, to);
            expensesTable.setItems(FXCollections.observableArrayList(records));
            totalLabel.setText(String.format(Locale.ROOT, "Total expenses: %,.2f", Money.fromMinorUnits(total)));
            statusLabel.setText(records.size() + " expense record(s) for the selected period.");
        } catch (Exception error) {
            AppLogger.error("Load pharmacy expense register", error);
            statusLabel.setText("Expense records could not be loaded. Check the selected date range.");
        }
    }
}
