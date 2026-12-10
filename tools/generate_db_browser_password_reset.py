#!/usr/bin/env python3
"""
Generate a DB Browser for SQLite SQL statement to reset a Medipharm password.

Requires argon2-cffi (install with: python -m pip install -r
tools/requirements-password-reset.txt). Passwords are hashed with Argon2id
using the same parameters and PHC string format as the Java application.
The password itself is never written to the generated SQL.
"""

import argparse
import base64
import getpass
import secrets
import sqlite3
from pathlib import Path

try:
    from argon2.low_level import Type, hash_secret
except ImportError as exc:
    raise SystemExit(
        "Missing Argon2 support. Install it with: "
        "python -m pip install -r tools/requirements-password-reset.txt"
    ) from exc


ARGON2_TIME_COST = 3
ARGON2_MEMORY_KIB = 65_536
ARGON2_PARALLELISM = 1
ARGON2_HASH_BYTES = 32
ARGON2_SALT_BYTES = 16


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Generate an Argon2id Medipharm password-reset SQL script."
    )
    parser.add_argument(
        "--database",
        default=str(Path.home() / ".medipharm" / "Medipharm.db"),
        help="Path to Medipharm.db",
    )
    parser.add_argument("--username", default="admin", help="Account username (default: admin)")
    args = parser.parse_args()

    database = Path(args.database).expanduser().resolve()
    if not database.is_file():
        raise SystemExit(f"Database not found: {database}")

    uri = database.as_uri() + "?mode=ro"
    with sqlite3.connect(uri, uri=True) as connection:
        user = connection.execute(
            "SELECT username FROM users WHERE username = ? AND active = 1",
            (args.username,),
        ).fetchone()
        if user is None:
            raise SystemExit(f"No active account named {args.username!r} was found.")

        columns = {
            row[1] for row in connection.execute("PRAGMA table_info(users)")
        }
        has_first_login_flag = "must_change_password" in columns
        has_audit_table = connection.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='audit_log'"
        ).fetchone() is not None

    first_password = getpass.getpass("New Medipharm password (minimum 10 characters): ")
    confirmation = getpass.getpass("Confirm new password: ")
    if len(first_password) < 10:
        raise SystemExit("Password must contain at least 10 characters.")
    if not any(character.isupper() for character in first_password) \
            or not any(character.isdigit() for character in first_password) \
            or not any(not character.isalnum() for character in first_password):
        raise SystemExit("Password must include an uppercase letter, a number, and a symbol.")
    if first_password != confirmation:
        raise SystemExit("The passwords do not match.")

    salt_bytes = secrets.token_bytes(ARGON2_SALT_BYTES)
    salt = base64.b64encode(salt_bytes).decode("ascii")
    secret_bytes = bytearray(first_password.encode("utf-8"))
    try:
        password_hash = hash_secret(
            secret=bytes(secret_bytes),
            salt=salt_bytes,
            time_cost=ARGON2_TIME_COST,
            memory_cost=ARGON2_MEMORY_KIB,
            parallelism=ARGON2_PARALLELISM,
            hash_len=ARGON2_HASH_BYTES,
            type=Type.ID,
            version=19,
        ).decode("ascii")
    finally:
        for index in range(len(secret_bytes)):
            secret_bytes[index] = 0
        first_password = ""
        confirmation = ""

    username_sql = args.username.replace("'", "''")
    statements = [
        "BEGIN IMMEDIATE;",
        "UPDATE users",
        "SET password_hash =",
        f"    '{password_hash}',",
        "    password_salt =",
        f"    '{salt}'" + ("," if has_first_login_flag else ""),
    ]
    if has_first_login_flag:
        statements.append("    must_change_password = 0")
    statements.extend([
        f"WHERE username = '{username_sql}' AND active = 1;",
        "SELECT changes() AS accounts_updated;",
    ])
    if has_audit_table:
        statements.extend([
            "INSERT INTO audit_log(username, action, details)",
            f"VALUES('{username_sql}', 'PASSWORD_RESET_VIA_DB_BROWSER',",
            "'Administrator password reset through DB Browser for SQLite using Argon2id.');",
        ])
    statements.append("COMMIT;")

    print("\n--- COPY EVERYTHING BELOW INTO DB BROWSER > EXECUTE SQL ---\n")
    print("\n".join(statements))
    print("\n--- END SQL ---")
    print("\nThe SQL contains an Argon2id hash and salt, not the plaintext password.")
    print("Close Medipharm before executing the SQL, then reopen it and sign in.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
