import os
from pathlib import Path
import sqlite3
import stat
import tempfile
import unittest
from contextlib import closing

from deploy.backup_sqlite import backup_database


class DeploymentBackupTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.data = self.root / "database"
        self.data.mkdir()
        self.vault = self.root / "backups"
        self.vault.mkdir(mode=0o700)
        self.out = self.vault / "memory-copy.sqlite3"

    def test_copies_committed_wal_data_to_standalone_owner_only_file(self):
        source = self.data / "memories.sqlite3"
        with closing(sqlite3.connect(source)) as active:
            active.execute("PRAGMA journal_mode=WAL")
            active.execute("PRAGMA wal_autocheckpoint=0")
            active.execute("CREATE TABLE test(value TEXT)")
            active.execute("INSERT INTO test VALUES ('included from WAL')")
            active.commit()
            self.assertTrue((self.data / "memories.sqlite3-wal").exists())
            backup_database(self.data, self.out, "memory")
        self.assertEqual([self.out], list(self.vault.iterdir()))
        self.assertEqual(0o600, stat.S_IMODE(self.out.stat().st_mode))
        with closing(sqlite3.connect(self.out)) as restored:
            self.assertEqual([("included from WAL",)], restored.execute("SELECT value FROM test").fetchall())
            self.assertEqual(("ok",), restored.execute("PRAGMA quick_check(1)").fetchone())

    def test_never_replaces_existing_output_or_creates_missing_source(self):
        with self.assertRaises(FileNotFoundError):
            backup_database(self.data, self.out, "memory")
        self.assertFalse((self.data / "memories.sqlite3").exists())
        with closing(sqlite3.connect(self.data / "memories.sqlite3")) as db:
            db.execute("CREATE TABLE test(value TEXT)")
        self.out.write_bytes(b"prior backup")
        with self.assertRaises(FileExistsError):
            backup_database(self.data, self.out, "memory")
        self.assertEqual(b"prior backup", self.out.read_bytes())
        self.assertEqual([self.out], list(self.vault.iterdir()))

    def test_rejects_public_destination_and_non_database_input(self):
        bad = self.data / "tasks.sqlite3"
        bad.write_bytes(b"not a database")
        os.chmod(self.vault, 0o755)
        with self.assertRaises(ValueError):
            backup_database(self.data, self.out, "tasks")
        os.chmod(self.vault, 0o700)
        with self.assertRaises(sqlite3.DatabaseError):
            backup_database(self.data, self.out, "tasks")
        self.assertEqual([], list(self.vault.iterdir()))
