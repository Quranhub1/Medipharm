# Medipharm

Medipharm is a desktop pharmacy management system for day-to-day community pharmacy operations. It combines medicine and batch inventory, point-of-sale checkout, patient registration, prescription dispensing, supplier purchasing, stock and expiry monitoring, user access control, pharmacy branding, and financial and operational reporting in one application.

## Money storage

All persisted monetary values use integer minor units (cents) in the `*_cents` columns. MEDIPHARM migrates existing `REAL` money values to cents during startup, verifies the migrated data through the schema migration tests, and then drops the legacy floating-point columns. New databases are created with cents columns only. POS, dispensing, purchasing, inventory-cost, payment, and reporting queries read and write the integer columns; floating-point values are used only at UI/model boundaries for display compatibility.

## Inventory scale and date handling

Inventory search and paging operate at the database layer. The page size limits only the number of rows rendered at once; it does not cap the number of medicines or batches that can be stored. Patient and inventory totals use SQLite 64-bit counts. Calendar-date expiry rules use the workstation's local date. Transaction timestamps are stored in UTC and converted to workstation-local time when displayed or grouped into daily reports.


## Database encryption at rest

MEDIPHARM uses the free SQLCipher Community Edition engine through Bloomberg Selekt JDBC (Java 21-compatible). The JDBC layer handles normal application queries; the Selekt native SQLite API is used for single-handle SQLCipher export operations.

- **Encryption key:** a cryptographically random 256-bit raw key is generated once and stored in the current operating-system user's credential store. Windows uses Windows Credential Manager; macOS uses Keychain; Linux uses the available GNOME Keyring or KWallet backend. The key is not written beside `Medipharm.db`.
- **First startup migration:** if the existing database has the standard plaintext SQLite header, MEDIPHARM exports it to an encrypted temporary database and a separate encrypted safety copy. Both encrypted files are opened with the new key and pass SQLCipher/integrity checks before the live database is replaced.
- **Fail-closed behavior:** if an encrypted database exists but its OS-stored key is unavailable or invalid, startup stops without replacing or recreating the database.
- **Backups and restore:** application-created backups are encrypted. Restore validates the candidate with the key before switching files and retains an encrypted rollback snapshot. Legacy plaintext backups are converted to an encrypted temporary file before restore; the original external backup file is not modified.
- **Database lifecycle:** the Selekt connection pool is closed before a database file is replaced and on application shutdown. The in-memory key buffers are cleared when the application shuts down.

The credential-store key is tied to the operating-system user profile. This protects a copied database file when the key is not copied with it; it does not protect against malware or another process already running as the same logged-in OS user, which may be able to request credentials from that user's store. Workstation access controls and session locking remain necessary.  Moving an encrypted database or backup to another workstation requires a secure key-transfer/recovery procedure; do not delete the original Windows/macOS/Linux credential-store entry or reformat the source workstation until that procedure is available and tested. Existing plaintext backups created before this upgrade are not retroactively encrypted. Securely remove them when they are no longer needed. App-level encryption does not guarantee forensic erasure of old plaintext blocks from SSDs, so full-disk encryption remains useful as defense in depth.

The test suite uses a test-only in-memory key provider. Production startup does not fall back to a plaintext key file or an unencrypted database.

## Current application version

**Version: 1.2.3**

Every distributable application update must increment the version in `pom.xml` and include a matching Git tag in the format `vMAJOR.MINOR.PATCH`. Use semantic versioning:

- **MAJOR**: incompatible changes that require a migration or materially change established behaviour.
- **MINOR**: backward-compatible features and substantial enhancements.
- **PATCH**: backward-compatible fixes and small improvements.

The dashboard footer displays the version embedded in the built application. The Windows installer uses the same Maven version. Push a matching version tag (for example, `v1.2.3`) to publish a GitHub Release containing the installer and generated release notes. A tag is rejected by the release workflow if it does not match the version in `pom.xml`.

## Technology

- Java 21
- JavaFX 21.0.2
- Maven
- SQLite
- Argon2id password hashing with transparent PBKDF2-SHA256 migration

## Application architecture

The application follows a layered structure:

- **Presentation:** JavaFX FXML views and controllers handle UI events and display state. Controllers call application services only; they do not issue SQL or call DAOs directly.
- **Application services:** `medipharm.services` owns use cases, validation, business rules and transaction boundaries.
- **Data access:** `medipharm.database` contains SQLite DAOs and parameterized SQL.
- **Persistence:** `medipharm.config.Database` owns connection configuration, additive migrations, indexes, triggers, backup/restore and WAL lifecycle.

`TransactionManager` provides a shared unit-of-work boundary for operations that must commit or roll back together. SQLite money values are stored canonically as integer cents; existing decimal columns are retained during the compatibility migration.

## System features

### Inventory and medicine records
- Maintain medicine and stock-batch records, including medicine name, strength, therapeutic category, dosage form, barcode, batch number, expiry date, quantity, selling price, and unit cost. Financial values are stored as integer minor units (cents) to avoid floating-point rounding drift.
- Keep batches as separate stock records so expiry and stock levels can be monitored independently. Medicine removal is a soft archive, preserving historical sale and dispensing references.
- Support medicine categories and a broad set of dosage forms.
- Update stock through purchase receiving and reduce stock through completed sales and dispensing.
- Prevent expired batches from being sold at POS checkout or selected for dispensing.

### Point of Sale and receipts
- Search stock by medicine, strength, batch, or barcode.
- Build a multi-item cart, change quantities, remove lines, and apply discounts.
- Record cash, card, and bank-transfer tender details, amount paid, and change.
- Commit completed sales in a database transaction and generate formatted receipts.
- Reprint saved receipts from the Reports screen. If the embedded receipt preview is unavailable, the application can open the saved receipt in the system browser.

### Patients and dispensing
- Register an unlimited number of patients with patient number, name, phone, age, sex, allergies, and clinical notes. Patient IDs use SQLite's 64-bit integer keys; the registry is paginated for performance, not capped.
- View patient dispensing history.
- Dispense available, unexpired medicine batches, optionally linking each dispensing record to a registered patient.
- Keep prescription dispensing records separate from retail POS transactions.

### Purchasing and suppliers
- Register suppliers and retain supplier contact details.
- Record received stock against a supplier, medicine or batch, invoice number, quantity, and unit cost.
- Increase on-hand stock when a purchase receipt is committed.
- Review purchase and receiving history.

### Alerts and notifications
- Monitor expired batches, critical and upcoming expiry, out-of-stock items, critical low stock, and low-stock items.
- Configure expiry warning and critical windows, stock thresholds, and automatic refresh interval from the administrator alert settings.
- Acknowledge alerts and retain acknowledgement information.
- Apply the configured global low-stock threshold to existing and newly added medicine records.
- Alerts are displayed inside the application; external SMS, email, and Windows notification delivery are not currently integrated.

### Overview and reporting
- Show daily sales, transaction count, medicine records, low-stock items, near-expiry items, registered patients, stock units, and gross-profit indicators on the Overview screen.
- Display a seven-day sales chart, stock by category, recent POS sales, top-selling medicines, and upcoming expiry alerts.
- Filter reports by date range and review POS sales, dispensing, purchase receipts, cost of goods sold (COGS), gross profit, and transactions with unknown historical costs.
- Preserve unit-cost snapshots on newly recorded sale and dispensing lines. Historical transactions without a recorded cost remain classified as unknown-cost rather than being assigned an invented cost.
- Gross profit is not net profit; it does not deduct overheads such as rent, wages, utilities, or taxes.

### Security, roles, and pharmacy identity
- Authenticate users with Argon2id password hashes (64 MiB memory, three iterations, one lane) and persistent per-username throttling: five failed attempts trigger a 15-minute lockout, including attempts against unknown usernames. Existing PBKDF2-SHA256 hashes are verified during migration and upgraded to Argon2id automatically after successful login. Password-reset SQL generation uses the same Argon2id parameters and requires the Python package listed in `tools/requirements-password-reset.txt`.
- Require passwords of at least 10 characters with an uppercase letter, a digit, and a symbol; prevent reuse of the current password and the previous five passwords.
- Use wipeable `char[]` buffers at authentication and password hashing boundaries; clear password fields immediately after submission.
- Generate an initial administrator credential file with owner-only POSIX permissions where supported; remove it after the bootstrap administrator's first successful login.
- Log internal exceptions for diagnostics while presenting generic failure messages in the user interface.
- Support ADMIN, PHARMACIST, and CASHIER roles with role-restricted access to user administration, purchasing, dispensing, and pharmacy settings.
- Allow administrators to create, activate or deactivate, and reset user accounts.
- Require users to change temporary passwords when prompted and provide a Change Password screen.
- Store the pharmacy name, motto, and logo in the application database and reuse the identity on the login screen, application window, dashboard, and receipts.
- Provide an administrator-only audit log viewer and database backup/restore tools. Restore validates SQLite integrity and retains an automatic pre-restore safety backup.
- Accept PNG, JPG/JPEG, GIF, BMP, TIFF, and WebP logo uploads; selected images are normalized to PNG for storage.

## Loading and progress feedback

- Database-backed screen loads and table searches use a delayed, reusable loading overlay so quick operations do not flash a spinner.
- Empty tables show animated YouTube-style skeleton rows while their data is loading. Existing table contents remain visible during refreshes rather than being replaced with fake records.
- The login action runs authentication on a background task. While sign-in is in progress, the Login button changes to a six-bar animated loader, the credential fields are disabled, and the password buffer is cleared after authentication.
- The dashboard domino loader and login loader are native JavaFX components; no embedded browser or external CSS runtime is required.

## Screen guide

### 1. Login
Authenticates the user and displays the configured pharmacy logo, name, and motto. It includes the live clock and branded background watermark treatment. The Login button changes into a six-bar animated progress indicator while authentication runs asynchronously. Users who must replace a temporary password are directed to the password-change flow.

### 2. Dashboard shell
Provides the main application workspace, pharmacy branding, navigation, and account context. The navigation opens the operational screens; access to restricted modules is checked against the signed-in user's role. The header displays the pharmacy identity and welcome information without a stock-total strip. The footer displays the installed application version.

### 3. Overview
Presents the pharmacy's operational snapshot: sales today, transactions, medicine records, low stock, expiry within 30 days, patients, stock units, and today's gross-profit and unknown-cost indicators. It also includes the seven-day sales trend, stock-category chart, recent sales, top-selling medicines, and expiry alerts.

### 4. Point of Sale
Supports medicine search and selection, cart management, quantity entry, discounts, payment method selection, tender amount, change calculation, sale completion, and receipt generation. Expired batches cannot be checked out.

### 5. Inventory and Batch Management
Lists medicine batches and their category, dosage form, batch number, expiry date, and stock. The entry form captures medicine details, barcode, batch, expiry, selling price, buying or unit cost, and opening stock.

### 6. Alerts and Notifications
Shows active inventory alerts with severity, alert type, medicine, batch, expiry, stock, details, and acknowledgement status. Users can refresh and acknowledge alerts. Administrators can configure expiry windows, stock thresholds, and automatic refresh behaviour.

### 7. Purchases and Stock Receiving
Allows supplier registration and records incoming stock using supplier, medicine or batch, invoice, quantity, and unit cost. The purchase table provides a history of received stock.

### 8. Dispense Medicine
Records medicine dispensed from an in-stock, unexpired batch. A registered patient can be selected optionally, along with the quantity to dispense.

### 9. Patients and Dispensing History
Provides patient search and a patient registry with patient number, name, and phone. Selecting a patient displays dispensing history; the registration form captures demographics, allergies, and clinical notes.

### 10. Sales, Purchases, and Dispensing Reports
Provides date-filtered operational and financial summaries for POS sales, dispensing, COGS, gross profit, unknown-cost transactions and revenue, purchase receipts, and stock valuation. The sales table supports selecting and reprinting a historical receipt.

### 11. User and Access Management
Allows administrators to create accounts, assign roles, activate or deactivate users, and reset passwords. The user table displays usernames, roles, and account status.

### 12. Pharmacy Identity Settings
Allows administrators to update the pharmacy name and motto and choose a logo image. Saved branding is reused across the application and generated receipts.

### 13. Change Password
Allows a signed-in user to verify the current password, enter and confirm a new password, or clear the form. Passwords must be at least 10 characters and include an uppercase letter, a digit and a symbol; current and previous five passwords cannot be reused.

### 14. Audit Log
Administrators can review the latest account, inventory, dispensing, purchasing and sales audit events, including timestamps, acting users, actions and event details.

## Data storage and safety

The runtime SQLite database is stored at ~/.medipharm/Medipharm.db. Startup applies additive schema migrations using CREATE TABLE IF NOT EXISTS and ALTER TABLE ADD COLUMN; existing medicines, patients, dispensing records, suppliers, purchases, and users are retained. Financial amounts are migrated to integer-cent columns and the legacy floating-point columns are removed after successful migration. Sales checkout, dispensing, patient registration and purchase receiving use explicit transactions. WAL is configured once at startup and checkpointed at shutdown. The schema migration source of truth is `src/medipharm/config/Database.java`; a duplicate standalone schema snapshot is intentionally not maintained. The database directory can be relocated with the `medipharm.dataDir` Java system property or `MEDIPHARM_DATA_DIR` environment variable. Rotating local diagnostic logs are stored under `~/.medipharm/logs/` (or the configured data directory's `logs` subfolder).

Back up the database before deploying an application update. Existing historical transactions without stored unit-cost snapshots remain unknown-cost in profit reporting. Cash, card, and bank-transfer tenders are recorded locally; no external payment gateway is connected. Refund processing and mobile-money payment integration are not currently included.

## Build and run

Build the application:

```bash
mvn clean package
```

Run the JavaFX application:

```bash
mvn javafx:run
```

## Current limitations

- Alerts are in-app; SMS, email, and native Windows notifications are not integrated.
- Card and bank-transfer payments are recorded as tender types; no payment processor is connected.
- Mobile-money integration and refund workflows are not included.
- Gross profit excludes transactions with unknown costs and does not deduct operating overheads.

## Windows installer

The Windows installer is generated by the **Windows installer** GitHub Actions workflow on pushes to `main` and on version-tag pushes. It packages the Java 21 runtime and application dependencies into a per-user Windows `.exe` installer, and creates Start Menu and desktop shortcuts. Download the `Medipharm-Windows-Installer-v<version>-<run number>` artifact from a completed branch build, or download the installer attached to the matching GitHub Release for a tagged version.

The installer is configured to upgrade the same application installation on subsequent runs. The SQLite database remains in the user's `~/.medipharm/Medipharm.db` directory and is not stored in the installation folder. Back up this database before installing an update. The installer is currently unsigned; Windows SmartScreen may display a publisher warning.

For a custom Windows installer icon, add `src/assets/medipharm.ico`; the packaging workflow will include it automatically when present.


## Session security, database migrations, and maintenance

- Authenticated dashboard sessions lock after **60 minutes without user input**. The user is returned to the sign-in screen and must authenticate again. Keyboard, mouse, and other JavaFX input in the main window or open dialogs resets the inactivity timer. Auxiliary and modal windows are closed when the session locks.
- SQLite WAL mode retains its native automatic checkpointing. MEDIPHARM additionally runs a non-blocking passive WAL checkpoint every 15 minutes and performs a truncating checkpoint during orderly shutdown.
- Database schema changes are tracked in `schema_version` and applied sequentially. Migration version 1 adopts the existing legacy-compatible schema; version 2 adds indexes for unknown-cost review and purchase-history lookups. Each numbered migration and its version marker commit atomically.
- Reports includes an administrator-only **Review Unknown Costs** workflow. Purchase history may provide a suggested unit cost, but it is explicitly a hint: the administrator must verify and confirm the amount. Corrections are written transactionally and recorded in the audit log. The application does not infer historical batch costs automatically.
- `ServiceResult<T>` provides typed validation, not-found, conflict, and system outcomes for service boundaries. New immutable `MedicineView` and `PatientView` projections are available; the patient list projection intentionally omits allergy and free-text clinical notes. Typed results are now used by the inventory, patient registration, POS checkout, dispensing, and stock-receipt screens; existing exception-based methods remain available for backward compatibility. The inventory and patient registry tables now consume paged immutable projections rather than persistence models.
- The DAO integration suite uses an isolated encrypted SQLCipher database and includes transactional rollback, schema migration, cost correction, and projection checks.

## Dependency vulnerability scanning

The `Dependency vulnerability scan` workflow runs on pull requests, pushes, weekly, and on demand. It uses OWASP Dependency-Check and fails the job for findings at CVSS 8.0 or higher. Reports are retained as workflow artifacts. NVD API credentials can be configured if rate limits make scheduled scans unreliable.

## Windows installer code signing

The Windows installer workflow supports Authenticode signing when the following GitHub Actions secrets are configured:

- `WINDOWS_CODESIGN_CERT_BASE64`: Base64-encoded PFX/PKCS#12 certificate, including its private key.
- `WINDOWS_CODESIGN_CERT_PASSWORD`: PFX password.

Optional repository variable `WINDOWS_CODESIGN_TIMESTAMP_URL` overrides the default RFC 3161 timestamp service. The workflow signs with SHA-256 and verifies the signature before publishing. If no certificate is configured, the installer remains unsigned and the workflow emits a warning; a trusted signature requires a valid code-signing certificate issued to the publisher.
