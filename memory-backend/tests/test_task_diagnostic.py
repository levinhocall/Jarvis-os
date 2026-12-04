import sqlite3
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import app
from task_queue import JobKind, TaskQueue


class TaskDiagnosticTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        settings = patch.multiple(app, DATA_DIR=self.root, DB_PATH=self.root / "memory.sqlite3",
                                  API_TOKEN="a" * 32, DEFAULT_SCOPE="test-owner")
        settings.start()
        self.addCleanup(settings.stop)
        self.queue = TaskQueue(self.root / "tasks.sqlite3")
        self.job_id = self.queue.enqueue("test-owner", "diagnostic", JobKind.LOCAL_HEALTH_CHECK)

    def test_result_only_after_real_memory_database_query(self):
        self.assertIsNone(app.get_task(self.job_id)["result"])
        self.assertTrue(app.run_one_local_task(self.queue, "test-owner"))
        self.assertEqual("queued", app.get_task(self.job_id)["status"])
        self.assertIsNone(app.get_task(self.job_id)["result"])
        app.initialize()
        self.assertTrue(app.run_one_local_task(self.queue, "test-owner"))
        self.assertEqual({"id": self.job_id, "kind": "local_health_check", "status": "succeeded",
                          "result": {"database_reachable": True}}, app.get_task(self.job_id))

    def test_no_result_for_cancelled_or_other_owner(self):
        self.assertTrue(self.queue.cancel("test-owner", self.job_id))
        self.assertIsNone(app.get_task(self.job_id)["result"])
        with patch.object(app, "DEFAULT_SCOPE", "other-owner"):
            with self.assertRaises(app.HTTPException) as error:
                app.get_task(self.job_id)
        self.assertEqual(404, error.exception.status_code)

    def test_legacy_success_has_no_unverified_result(self):
        legacy_path = self.root / "legacy-tasks.sqlite3"
        with sqlite3.connect(legacy_path) as db:
            db.execute("""CREATE TABLE local_task_queue (
                id TEXT PRIMARY KEY, owner TEXT NOT NULL, request_key TEXT NOT NULL,
                kind TEXT NOT NULL, status TEXT NOT NULL, attempts INTEGER NOT NULL DEFAULT 0,
                token TEXT, expiry REAL, created REAL NOT NULL, UNIQUE(owner, request_key))""")
            db.execute("""INSERT INTO local_task_queue(id,owner,request_key,kind,status,created)
                          VALUES ('legacy','test-owner','legacy','local_health_check','succeeded',0)""")
        legacy_queue = TaskQueue(legacy_path)
        self.assertEqual((JobKind.LOCAL_HEALTH_CHECK, "succeeded", False),
                         legacy_queue.snapshot("test-owner", "legacy"))
