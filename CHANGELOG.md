# Changelog

## 1.2.2 — SQLite and architecture hardening

- Introduced service boundaries for authentication, user management, inventory, patients, reports, overview and audit log access; JavaFX controllers no longer call DAOs or execute SQL directly.
- Added a shared transaction manager for atomic service operations.
- Removed application-level patient-count limits; patient identifiers now use 64-bit Java values, with long-index paging and on-demand dispensing search.
- Migrated monetary data to integer cents and enforced dispensing/POS line-total consistency with SQLite triggers.
- Added indexes, updated-at triggers, medicine soft-archiving, configurable database location, WAL checkpointing, database backup/restore and rotating local logs.
- Added administrator audit log viewer and low-stock/out-of-stock row highlighting.
- Added automated tests for cents arithmetic, cents persistence, patient registry paging beyond 1,000 records, and database backup/restore.
