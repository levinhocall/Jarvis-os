from contextlib import closing
from pathlib import Path
import sqlite3
import tempfile
import unittest

from deploy.backup_sqlite import backup_database
from deploy.verify_snapshot import verify_snapshot
from task_queue import TaskQueue


class SnapshotVerificationTest(unittest.TestCase):
    def test_accepts_real_task_snapshot_without_changes_and_rejects_wrong_kind(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            live = root / "tasks.sqlite3"
            snapshot = root / "tasks-backup.sqlite3"
            TaskQueue(live)
            backup_database(root, snapshot, "tasks")
            before = snapshot.read_bytes()
            verify_snapshot("tasks", snapshot)
            self.assertEqual(before, snapshot.read_bytes())
            with self.assertRaisesRegex(ValueError, "expected JARVIS table"):
                verify_snapshot("memory", snapshot)
            with self.assertRaisesRegex(ValueError, "active database"):
                live.chmod(0o600)
                verify_snapshot("tasks", live)
            sidecar = root / "tasks-backup.sqlite3-wal"
            sidecar.write_bytes(b"synthetic sidecar")
            with self.assertRaisesRegex(ValueError, "sidecars"):
                verify_snapshot("tasks", snapshot)

    def test_rejects_incomplete_schema_public_file_and_symlink(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            snapshot = root / "missing-columns.sqlite3"
            with closing(sqlite3.connect(snapshot)) as db:
                db.execute("CREATE TABLE local_task_queue (id TEXT PRIMARY KEY)")
            snapshot.chmod(0o600)
            with self.assertRaisesRegex(ValueError, "missing required"):
                verify_snapshot("tasks", snapshot)
            linked = root / "linked.sqlite3"
            linked.symlink_to(snapshot)
            with self.assertRaisesRegex(ValueError, "private regular file"):
                verify_snapshot("tasks", linked)
            snapshot.chmod(0o644)
            with self.assertRaisesRegex(ValueError, "private regular file"):
                verify_snapshot("tasks", snapshot)
