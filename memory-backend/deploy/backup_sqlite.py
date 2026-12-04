"""Create one verified, owner-private local snapshot. Does not restore or upload data."""

import argparse
from contextlib import closing, suppress
import os
from pathlib import Path
import sqlite3
import stat
import sys
import tempfile
import time

DATABASES = {"memory": "memories.sqlite3", "tasks": "tasks.sqlite3"}
MAX_SECONDS = 45


def backup_database(data_dir: Path, destination: Path, database: str) -> None:
    """Use SQLite's online backup API, including committed data still in its WAL."""
    source = data_dir / DATABASES[database]
    if not stat.S_ISREG(source.lstat().st_mode):
        raise ValueError("Source database must be a regular file.")
    parent = destination.parent
    directory = parent.lstat()
    if not stat.S_ISDIR(directory.st_mode) or directory.st_uid != os.geteuid() or directory.st_mode & 0o077:
        raise ValueError("Destination must be in a directory owned by you with no group or public permissions.")

    fd, path = tempfile.mkstemp(prefix=".jarvis-backup-", dir=parent)
    temporary = Path(path)
    try:
        os.close(fd)
        deadline = time.monotonic() + MAX_SECONDS

        def check_deadline(_status, _remaining, _total):
            if time.monotonic() > deadline:
                raise TimeoutError("SQLite backup exceeded its time limit.")

        # mode=ro opens the existing database and never creates an empty source.
        with closing(sqlite3.connect(source.absolute().as_uri() + "?mode=ro", uri=True, timeout=2)) as original, \
             closing(sqlite3.connect(temporary, timeout=2)) as copy:
            original.backup(copy, pages=128, progress=check_deadline, sleep=0.05)
            if copy.execute("PRAGMA journal_mode=DELETE").fetchone() != ("delete",):
                raise sqlite3.DatabaseError("Backup could not be made independent of its WAL.")
            copy.set_progress_handler(lambda: int(time.monotonic() > deadline), 1_000)
            if copy.execute("PRAGMA quick_check(1)").fetchall() != [("ok",)]:
                raise sqlite3.DatabaseError("SQLite backup integrity check failed.")

        with temporary.open("rb") as completed:
            os.fsync(completed.fileno())
        # Hard-link publishes the verified file without replacing any existing backup.
        os.link(temporary, destination)
        temporary.unlink()
        parent_fd = os.open(parent, os.O_RDONLY | os.O_DIRECTORY)
        try:
            os.fsync(parent_fd)
        finally:
            os.close(parent_fd)
    finally:
        with suppress(FileNotFoundError):
            temporary.unlink()


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("database", choices=sorted(DATABASES))
    parser.add_argument("--data-dir", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path, help="New file in an owner-private directory")
    args = parser.parse_args(argv)
    try:
        backup_database(args.data_dir, args.output, args.database)
    except (KeyError, OSError, sqlite3.Error, ValueError):
        print("Backup could not be confirmed. Check the source, destination permissions or existing output.", file=sys.stderr)
        return 1
    print("Verified local SQLite snapshot written.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
