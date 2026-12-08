# Database schema management

The runtime SQLite schema and additive migrations are maintained in:

- `src/medipharm/config/Database.java`

That migration code is the single source of truth. Do not maintain a second, independently edited DDL snapshot here. Startup applies additive changes with `CREATE TABLE IF NOT EXISTS`, column checks, indexes, triggers, and data migrations so existing pharmacy records are retained.

The database file is stored in `~/.medipharm/Medipharm.db` by default. Set the `medipharm.dataDir` Java system property or `MEDIPHARM_DATA_DIR` environment variable to relocate it.
