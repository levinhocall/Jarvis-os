import sqlite3
import tempfile
import unittest
from contextlib import closing
from pathlib import Path
from unittest.mock import patch

import httpx

import app
from task_queue import JobKind, TaskQueue


class TaskContentionHttpTest(unittest.IsolatedAsyncioTestCase):
    async def test_real_sqlite_lock_returns_redacted_retry_response_after_auth(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "private-tasks.sqlite"
            queue = TaskQueue(path)
            job = queue.enqueue("owner", "existing", JobKind.LOCAL_HEALTH_CHECK)
            real_connect = sqlite3.connect

            def short_timeout(*args, **kwargs):
                kwargs["timeout"] = 0.02
                return real_connect(*args, **kwargs)

            with patch.multiple(app, API_TOKEN="a" * 32, DEFAULT_SCOPE="owner"), \
                    patch.object(app, "task_queue_for_request", return_value=queue), \
                    closing(real_connect(path)) as blocker, patch.object(sqlite3, "connect", short_timeout):
                blocker.execute("BEGIN EXCLUSIVE")
                async with httpx.AsyncClient(
                    transport=httpx.ASGITransport(app=app.app), base_url="http://test",
                ) as client:
                    self.assertEqual(401, (await client.get(f"/v1/tasks/{job}")).status_code)
                    auth = {"Authorization": "Bearer " + "a" * 32}
                    for method, route, body in (
                        ("GET", f"/v1/tasks/{job}", None),
                        ("DELETE", f"/v1/tasks/{job}", None),
                        ("POST", "/v1/tasks", {"kind": "local_health_check", "request_key": "new"}),
                    ):
                        response = await client.request(method, route, json=body, headers=auth)
                        self.assertEqual(503, response.status_code)
                        self.assertEqual("1", response.headers["Retry-After"])
                        self.assertEqual({"detail": "Task storage is temporarily busy"}, response.json())
                    blocker.rollback()
                    self.assertEqual(200, (await client.get(f"/v1/tasks/{job}", headers=auth)).status_code)
