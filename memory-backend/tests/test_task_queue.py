import tempfile
import unittest
from pathlib import Path

from task_queue import JobKind, TaskQueue


class TaskQueueTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path = Path(self.tmp.name) / "tasks.sqlite"
        self.now = 1000
        self.queue = TaskQueue(self.path, lambda: self.now)

    def enqueue(self, owner="owner"):
        return self.queue.enqueue(owner, "request", JobKind.LOCAL_HEALTH_CHECK)

    def test_owner_partition_idempotency_and_restart(self):
        first = self.enqueue()
        self.assertEqual(first, self.enqueue())
        self.assertNotEqual(first, self.enqueue("other"))
        self.assertIsNone(self.queue.status("other", first))
        self.assertFalse(self.queue.cancel("other", first))
        self.assertEqual(first, TaskQueue(self.path, lambda: self.now).claim("owner").job_id)

    def test_expired_lease_and_cancel_are_fenced(self):
        first = self.enqueue()
        old = self.queue.claim("owner")
        self.assertIsNone(self.queue.claim("owner"))
        self.now += TaskQueue.LEASE_SECONDS
        self.assertFalse(self.queue.finish("owner", old, ok=True))
        fresh = self.queue.claim("owner")
        self.assertEqual(2, fresh.attempt)
        self.assertFalse(self.queue.finish("owner", old, ok=True))
        self.assertFalse(self.queue.finish("other", fresh, ok=True))
        self.assertTrue(self.queue.cancel("owner", first))
        self.assertFalse(self.queue.finish("owner", fresh, ok=True))
        self.assertEqual("cancelled", self.queue.status("owner", first))

    def test_retry_limit(self):
        first = self.enqueue()
        for attempt in range(1, TaskQueue.MAX_ATTEMPTS + 1):
            lease = self.queue.claim("owner")
            self.assertEqual(attempt, lease.attempt)
            self.assertTrue(self.queue.finish("owner", lease, ok=False, retryable=True))
        self.assertIsNone(self.queue.claim("owner"))
        self.assertEqual("failed", self.queue.status("owner", first))
