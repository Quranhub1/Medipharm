# Changelog

## 1.2.5 — Windows installer upgrade

- Increment the application version so Windows Installer treats this build as a valid upgrade over installed 1.2.4 packages.
- Retain the existing stable jpackage upgrade UUID to preserve the product upgrade path across releases.
- Keep the installer licence terms, application icon, Start menu entry, and desktop shortcut in the Windows packaging workflow.


## 1.2.4 — Inventory scale and date consistency

- Keep database-level inventory search and paging; page display limits do not cap medicine or batch records.
- Validate SQLite table and column identifiers before constructing schema DDL.
- Use workstation-local calendar dates for inventory entry and expiry cutoffs.
- Convert UTC sales, purchase, dispensing and audit timestamps to workstation-local time for display and daily reporting.

## 1.2.3 — Service-owned validation

- Move form parsing and business validation for inventory, patients, POS, dispensing and purchasing from JavaFX controllers into application services.
- Add connection-aware medicine DAO methods so inventory services own transaction boundaries.
- Move dispensable batch filtering into the inventory service.
- Preserve uncapped patient registry, 64-bit IDs and long-index paging from 1.2.2.

## 1.2.2 — SQLite and architecture hardening

- Introduced service boundaries for authentication, user management, inventory, patients, reports, overview and audit log access; JavaFX controllers no longer call DAOs or execute SQL directly.
- Added a shared transaction manager for atomic service operations.
- Removed application-level patient-count limits; patient identifiers now use 64-bit Java values, with long-index paging and on-demand dispensing search.
- Migrated monetary data to integer cents and enforced dispensing/POS line-total consistency with SQLite triggers.
- Added indexes, updated-at triggers, medicine soft-archiving, configurable database location, WAL checkpointing, database backup/restore and rotating local logs.
- Added administrator audit log viewer and low-stock/out-of-stock row highlighting.
- Added automated tests for cents arithmetic, cents persistence, patient registry paging beyond 1,000 records, and database backup/restore.
