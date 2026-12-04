"""Check an owner-private JARVIS SQLite snapshot without opening a live database."""

import argparse
import os
from contextlib import closing
from pathlib import Path
import sqlite3
import stat
import sys
import time

SCHEMAS = {
    "memory": ("memories", frozenset({
        "id", "scope", "content", "metadata_json", "embedding_json",
        "content_hash", "created_at", "updated_at", "deleted_at",
    })),
    "tasks": ("local_task_queue", frozenset({
        "id", "owner", "request_key", "kind", "status", "attempts", "token",
        "expiry", "created", "database_reachable", "terminal_at",
    })),
}


def verify_snapshot(kind: str, snapshot: Path) -> None:
    """Check a completed backup in a stable, operator-controlled directory."""
    table, required = SCHEMAS[kind]
    directory = snapshot.parent.lstat()
    source = snapshot.lstat()
    if (not stat.S_ISDIR(directory.st_mode) or directory.st_uid != os.geteuid()
            or source.st_uid != os.geteuid()
            or directory.st_mode & 0o077 or not stat.S_ISREG(source.st_mode)
            or source.st_mode & 0o077 or source.st_nlink != 1):
        raise ValueError("Expected a private regular file in a private directory.")
    if snapshot.name in {"tasks.sqlite3", "memories.sqlite3"}:
        raise ValueError("Use a separately named backup, not an active database filename.")
    if any(Path(str(snapshot) + suffix).exists() or Path(str(snapshot) + suffix).is_symlink()
           for suffix in ("-wal", "-shm", "-journal")):
        raise ValueError("Snapshot must be standalone, with no SQLite sidecars.")
    with snapshot.open("rb") as stream:
        header = stream.read(20)
    if not header.startswith(b"SQLite format 3\x00") or header[18:20] != b"\x01\x01":
        raise ValueError("Expected a standalone rollback-journal SQLite snapshot.")
    deadline = time.monotonic() + 45
    uri = snapshot.absolute().as_uri() + "?mode=ro&immutable=1"
    with closing(sqlite3.connect(uri, uri=True, timeout=2)) as db:
        db.execute("PRAGMA query_only=ON")
        db.execute("PRAGMA trusted_schema=OFF")
        db.set_progress_handler(lambda: int(time.monotonic() >= deadline), 1_000)
        table_type = db.execute(
            "SELECT type FROM pragma_table_list WHERE schema = 'main' AND name = ?", (table,)
        ).fetchone()
        if table_type != ("table",):
            raise ValueError("Snapshot does not contain the expected JARVIS table.")
        columns = {row[0] for row in db.execute("SELECT name FROM pragma_table_info(?)", (table,))}
        if not required <= columns:
            raise ValueError("Snapshot is missing required JARVIS schema columns.")
        if db.execute("PRAGMA main.quick_check(1)").fetchall() != [("ok",)]:
            raise ValueError("Snapshot failed the SQLite integrity check.")


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("kind", choices=sorted(SCHEMAS))
    parser.add_argument("snapshot", type=Path, help="Completed snapshot; not an active database")
    args = parser.parse_args(argv)
    try:
        verify_snapshot(args.kind, args.snapshot)
    except (OSError, ValueError, sqlite3.Error):
        print("Snapshot not verified. Check private permissions, file type and schema.", file=sys.stderr)
        return 1
    print("Snapshot schema and integrity verified. No restore performed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
