# Medipharm

A desktop pharmacy management system for medicine inventory, dispensing, sales, reporting, user management, batch tracking, expiry monitoring, and FEFO/FIFO stock management. Built with Java, JavaFX, and SQLite.

## Current development baseline

This repository records the Medipharm state reached during the current development cycle before the next repair cycle.

### Test environment

- Java: JDK 21.0.10
- JavaFX: 21.0.2
- SQLite JDBC: 3.51.3.0
- IntelliJ IDEA: 2025.3.4
- Windows desktop environment

### Known issues from the latest local test

1. `MedicineDAO.getAllMedicines()` can throw `java.sql.SQLException: database connection closed`.
2. `DashboardController.loadScreen()` currently casts every loaded FXML root to `AnchorPane`; some screens are `BorderPane` or `VBox`, causing `ClassCastException`.
3. `InventoryController.initialize()` reports `SearchButton` as null, indicating an FXML/controller `fx:id` mismatch or missing control.
4. `Users.fxml` has a resource-location problem (`IllegalStateException: Location is not set`).
5. Some FXML files were authored with JavaFX API 25 while the application runtime is JavaFX 21.0.2. Dashboard.fxml has been aligned to JavaFX 21 in this baseline.

## Development workflow

This repository is intended to be the working source for the ongoing Medipharm repair. Changes will be made incrementally, tested through the local/CLI JavaFX runtime, and committed after verification.
