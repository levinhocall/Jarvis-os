import asyncio
import sqlite3
import tempfile
import unittest
from contextlib import closing
from pathlib import Path
from unittest.mock import patch

import app
from task_queue import JobKind, TaskQueue


class TaskQueueLifecycleTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        root = Path(temp.name)
        settings = patch.multiple(app, DATA_DIR=root, DB_PATH=root / "memories.sqlite3",
                                  API_TOKEN="a" * 32, DEFAULT_SCOPE="test-owner",
                                  WARM_EMBEDDINGS_ON_STARTUP=False)
        settings.start()
        self.addCleanup(settings.stop)

    async def test_get_and_cancel_reuse_single_initialized_queue(self):
        async def idle(queue):
            await asyncio.Event().wait()

        with patch.object(app, "TaskQueue", wraps=TaskQueue) as constructor, \
                patch.object(app, "serve_local_tasks", side_effect=idle):
            async with app.lifespan(app.app):
                submitted = app.submit_task(app.SubmitTask(kind=JobKind.LOCAL_HEALTH_CHECK, request_key="once"))
                with closing(sqlite3.connect(app.DATA_DIR / "tasks.sqlite3")) as writer:
                    writer.execute("BEGIN IMMEDIATE")
                    self.assertEqual("queued", app.get_task(submitted["id"])["status"])
                self.assertTrue(app.cancel_task(submitted["id"])["cancelled"])
                self.assertEqual("cancelled", app.get_task(submitted["id"])["status"])
                constructor.assert_called_once_with(app.DATA_DIR / "tasks.sqlite3")
            self.assertIsNone(app.app.state.task_queue)

    async def test_direct_calls_without_lifespan_keep_working(self):
        submitted = app.submit_task(app.SubmitTask(kind=JobKind.LOCAL_HEALTH_CHECK, request_key="direct"))
        self.assertEqual("queued", app.get_task(submitted["id"])["status"])
