import sqlite3
import tempfile
import unittest
from pathlib import Path

from task_queue import JobKind, TaskQueue


class RetentionTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.path = Path(temporary.name) / "tasks.sqlite3"
        self.now = 1000
        self.queue = TaskQueue(self.path, lambda: self.now)

    def add(self, key, owner="alice"):
        return self.queue.enqueue(owner, key, JobKind.LOCAL_HEALTH_CHECK)

    def test_retention_starts_at_terminal_state_and_survives_restart(self):
        first = self.add("same")
        self.now += 2 * self.queue.RETENTION_SECONDS
        self.assertEqual(first, self.add("same"))  # Queued is never expired.
        lease = self.queue.claim("alice")
        self.assertTrue(self.queue.finish("alice", lease, ok=True))
        self.queue = TaskQueue(self.path, lambda: self.now)
        self.now += self.queue.RETENTION_SECONDS - 1
        self.assertEqual(first, self.add("same"))
        self.now += 1
        replacement = self.add("same")
        self.assertNotEqual(first, replacement)
        self.assertIsNone(self.queue.status("alice", first))

    def test_only_owners_terminal_jobs_are_pruned_in_bounded_batches(self):
        old = [self.add(f"old-{i}") for i in range(self.queue.CLEANUP_BATCH + 1)]
        for job in old:
            self.assertTrue(self.queue.cancel("alice", job))
        foreign = self.add("foreign", "bob")
        self.assertTrue(self.queue.cancel("bob", foreign))
        active = self.add("active")
        self.assertEqual(active, self.queue.claim("alice").job_id)
        self.now += self.queue.RETENTION_SECONDS
        self.add("new")
        self.assertEqual(1, sum(self.queue.status("alice", job) == "cancelled" for job in old))
        self.assertEqual("cancelled", self.queue.status("bob", foreign))
        self.assertEqual("running", self.queue.status("alice", active))

    def test_legacy_terminal_records_keep_a_full_window_from_upgrade(self):
        path = self.path.with_name("legacy.sqlite3")
        db = sqlite3.connect(path)
        try:
            with db:
                db.execute("""CREATE TABLE local_task_queue (
                    id TEXT PRIMARY KEY, owner TEXT NOT NULL, request_key TEXT NOT NULL,
                    kind TEXT NOT NULL, status TEXT NOT NULL, attempts INTEGER NOT NULL DEFAULT 0,
                    token TEXT, expiry REAL, created REAL NOT NULL, database_reachable INTEGER,
                    UNIQUE(owner, request_key))""")
                db.execute("""INSERT INTO local_task_queue(id,owner,request_key,kind,status,created)
                              VALUES ('legacy','alice','legacy','local_health_check','succeeded',0)""")
        finally:
            db.close()
        self.now = 3 * self.queue.RETENTION_SECONDS
        self.queue = TaskQueue(path, lambda: self.now)
        self.now += self.queue.RETENTION_SECONDS - 1
        self.assertEqual("legacy", self.add("legacy"))
        self.now += 1
        self.assertNotEqual("legacy", self.add("legacy"))
