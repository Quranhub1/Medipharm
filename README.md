# Medipharm

Desktop pharmacy management system built for Java 21 + JavaFX 21.0.2 + SQLite.

## Architecture
- `medipharm.config` — application/database configuration
- `medipharm.models` — domain models
- `medipharm.database` — DAO/data-access layer; every operation owns and closes its connection
- `medipharm.services` — business rules such as stock calculations and dispensing
- `medipharm.controllers` — JavaFX controllers
- `src/views` — FXML UI screens
- `src/main/resources` is not required by the current IntelliJ layout; resources remain under `src/views` for compatibility with the existing project
- `database/schema.sql` — reference schema
- `data/Medipharm.db` — local runtime database, not committed

## Design decisions
1. JavaFX FXML targets **JavaFX 21**, matching the installed runtime. The previous API 25 warning is removed.
2. Dashboard navigation loads `Parent` into a `StackPane`; screens are no longer forced to be `AnchorPane`. This removes the `BorderPane/VBox cannot be cast to AnchorPane` failures.
3. SQLite connections are opened per DAO operation with try-with-resources. A closed shared connection can therefore no longer poison later screens.
4. Database schema initialization happens once at application startup.
5. Maven is included so the project has a reproducible CLI build/run path.

## First login
- Username: `admin`
- Password: `admin123`

Change authentication to password hashing before production deployment.

## CLI
With Maven installed:

```text
mvn clean javafx:run
```

The next development phase is to rebuild each module from this clean baseline, then test from login -> dashboard -> inventory -> dispensing -> reports -> users, fixing each error at its source rather than patching symptoms.
