import shutil
import stat
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import app
from deploy.backup_sqlite import backup_database
from deploy.verify_snapshot import verify_snapshot
from task_queue import JobKind, TaskQueue


class TaskBackupRecoveryTests(unittest.TestCase):
    def test_finished_task_recovers_into_a_fresh_private_data_directory(self):
        owner = "rehearsal-owner"
        other = "unrelated-owner"
        key = "completed-check"
        kind = JobKind.LOCAL_HEALTH_CHECK
        expected = (kind, "succeeded", True)
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            source = root / "source"
            vault = root / "vault"
            recovery = root / "recovery"
            for directory in (source, vault, recovery):
                directory.mkdir(mode=0o700)

            original = TaskQueue(source / "tasks.sqlite3")
            task_id = original.enqueue(owner, key, kind)
            with patch.multiple(app, DATA_DIR=source, DB_PATH=source / "memories.sqlite3"):
                app.initialize()
                self.assertTrue(app.run_one_local_task(original, owner))
            self.assertEqual(expected, original.snapshot(owner, task_id))

            snapshot = vault / "tasks-snapshot.sqlite3"
            backup_database(source, snapshot, "tasks")
            verify_snapshot("tasks", snapshot)
            self.assertEqual(0o600, stat.S_IMODE(snapshot.stat().st_mode))

            self.assertEqual([], list(recovery.iterdir()))
            restored_path = recovery / "tasks.sqlite3"
            shutil.copy2(snapshot, restored_path)
            self.assertEqual(0o700, stat.S_IMODE(recovery.stat().st_mode))
            self.assertEqual(0o600, stat.S_IMODE(restored_path.stat().st_mode))
            restored = TaskQueue(restored_path)
            self.assertEqual(expected, restored.snapshot(owner, task_id))
            self.assertEqual(task_id, restored.enqueue(owner, key, kind))
            self.assertIsNone(restored.snapshot(other, task_id))
            self.assertFalse(restored.cancel(other, task_id))
            other_task = restored.enqueue(other, key, kind)
            self.assertNotEqual(task_id, other_task)
            self.assertIsNone(restored.snapshot(owner, other_task))
            self.assertIsNone(original.snapshot(other, other_task))
            self.assertEqual(expected, restored.snapshot(owner, task_id))
