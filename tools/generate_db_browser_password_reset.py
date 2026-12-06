#!/usr/bin/env python3
"""
Generate a DB Browser for SQLite SQL statement to reset a Medipharm password.

The password is entered with terminal input hidden. Only the PBKDF2 hash and
salt are written to the generated SQL; the plaintext password is never saved.
"""

import argparse
import base64
import getpass
import hashlib
import secrets
import sqlite3
from pathlib import Path


ITERATIONS = 210_000
HASH_BYTES = 32


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Generate a secure Medipharm password-reset SQL script."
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
    if first_password != confirmation:
        raise SystemExit("The passwords do not match.")

    salt = base64.b64encode(secrets.token_bytes(16)).decode("ascii")
    password_hash = base64.b64encode(
        hashlib.pbkdf2_hmac(
            "sha256",
            first_password.encode("utf-8"),
            base64.b64decode(salt),
            ITERATIONS,
            dklen=HASH_BYTES,
        )
    ).decode("ascii")

    # Clear references as soon as the derived key has been produced.
    first_password = ""
    confirmation = ""

    username_sql = args.username.replace("'", "''")
    statements = [
        "BEGIN IMMEDIATE;",
        "UPDATE users",
        "SET password = '[managed]',",
        f"    password_hash = '{password_hash}',",
        f"    password_salt = '{salt}'" + ("," if has_first_login_flag else ""),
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
            "'Administrator password reset through DB Browser for SQLite.');",
        ])
    statements.append("COMMIT;")

    print("\n--- COPY EVERYTHING BELOW INTO DB BROWSER > EXECUTE SQL ---\n")
    print("\n".join(statements))
    print("\n--- END SQL ---")
    print("\nThe SQL contains only a password hash and salt, not the plaintext password.")
    print("Close Medipharm before executing the SQL, then reopen it and sign in.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
