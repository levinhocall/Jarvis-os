import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import httpx

import app as memory


class TaskApiTests(unittest.IsolatedAsyncioTestCase):
    async def test_authorized_health_job_persists_and_can_complete_or_cancel(self):
        token = "j" * 40
        headers = {"Authorization": f"Bearer {token}"}
        with tempfile.TemporaryDirectory() as tmp, patch.object(memory, "DATA_DIR", Path(tmp)), \
             patch.object(memory, "DB_PATH", Path(tmp) / "memories.sqlite3"), \
             patch.object(memory, "API_TOKEN", token), patch.object(memory, "DEFAULT_SCOPE", "owner"):
            memory.initialize()
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=memory.app), base_url="http://test") as client:
                payload = {"request_key": "first", "kind": "local_health_check"}
                self.assertEqual(401, (await client.post("/v1/tasks", json=payload)).status_code)
                self.assertEqual(422, (await client.post("/v1/tasks", json={**payload, "kind": "shell"}, headers=headers)).status_code)
                self.assertEqual(422, (await client.post("/v1/tasks", json={**payload, "owner": "other"}, headers=headers)).status_code)
                created = await client.post("/v1/tasks", json=payload, headers=headers)
                self.assertEqual(202, created.status_code)
                task = created.json()
                self.assertEqual("queued", task["status"])
                queue = memory.TaskQueue(Path(tmp) / "tasks.sqlite3")
                self.assertTrue(memory.run_one_local_task(queue, "owner"))
                found = await client.get(f"/v1/tasks/{task['id']}", headers=headers)
                self.assertEqual("succeeded", found.json()["status"])
                self.assertEqual("local_health_check", found.json()["kind"])
                self.assertEqual({"database_reachable": True}, found.json()["result"])
                duplicate = await client.post("/v1/tasks", json=payload, headers=headers)
                self.assertEqual({"id": task["id"], "status": "succeeded"}, duplicate.json())

                queued = await client.post("/v1/tasks", json={**payload, "request_key": "second"}, headers=headers)
                cancelled = await client.delete(f"/v1/tasks/{queued.json()['id']}", headers=headers)
                self.assertEqual("cancelled", cancelled.json()["status"])
                self.assertFalse(memory.run_one_local_task(queue, "owner"))
