import asyncio
import tempfile
import unittest
from contextlib import asynccontextmanager
from pathlib import Path
from unittest.mock import patch

import httpx

import app


@asynccontextmanager
async def running_asgi(application):
    incoming = asyncio.Queue()
    events = asyncio.Queue()
    lifecycle = asyncio.create_task(application(
        {"type": "lifespan", "asgi": {"version": "3.0", "spec_version": "2.0"}, "state": {}},
        incoming.get,
        events.put,
    ))
    try:
        await incoming.put({"type": "lifespan.startup"})
        startup = await asyncio.wait_for(events.get(), timeout=5)
        if startup["type"] != "lifespan.startup.complete":
            raise AssertionError(startup["type"])
        try:
            async with httpx.AsyncClient(
                transport=httpx.ASGITransport(app=application), base_url="http://test",
            ) as client:
                yield client
        finally:
            await incoming.put({"type": "lifespan.shutdown"})
            shutdown = await asyncio.wait_for(events.get(), timeout=5)
            if shutdown["type"] != "lifespan.shutdown.complete":
                raise AssertionError(shutdown["type"])
            await asyncio.wait_for(lifecycle, timeout=5)
    finally:
        if not lifecycle.done():
            lifecycle.cancel()
        await asyncio.gather(lifecycle, return_exceptions=True)


class TaskWorkerRestartHttpTests(unittest.IsolatedAsyncioTestCase):
    async def test_real_worker_result_survives_asgi_restart(self):
        token = "t" * 32
        auth = {"Authorization": f"Bearer {token}"}
        payload = {"kind": "local_health_check", "request_key": "restart-check"}
        with tempfile.TemporaryDirectory() as tmp, patch.multiple(
            app,
            DATA_DIR=Path(tmp),
            DB_PATH=Path(tmp) / "memories.sqlite3",
            API_TOKEN=token,
            DEFAULT_SCOPE="owner",
            REQUIRE_AUTH=True,
            WARM_EMBEDDINGS_ON_STARTUP=False,
        ), patch.object(app, "model", side_effect=AssertionError("local task must not load a model")) as model:
            async with running_asgi(app.app) as client:
                initial_queue = app.app.state.task_queue
                created = await client.post("/v1/tasks", headers=auth, json=payload)
                self.assertEqual(202, created.status_code)
                task_id = created.json()["id"]
                url = f"/v1/tasks/{task_id}"

                async def wait_for_worker():
                    while True:
                        response = await client.get(url, headers=auth)
                        self.assertEqual(200, response.status_code)
                        record = response.json()
                        if record["status"] == "succeeded":
                            return record
                        self.assertIn(record["status"], {"queued", "running"})
                        await asyncio.sleep(0.05)

                completed = await asyncio.wait_for(wait_for_worker(), timeout=5)
                self.assertEqual({"database_reachable": True}, completed["result"])

            self.assertIsNone(app.app.state.task_queue)
            async with running_asgi(app.app) as client:
                self.assertIsNot(initial_queue, app.app.state.task_queue)
                self.assertEqual(401, (await client.get(url)).status_code)
                after_restart = await client.get(url, headers=auth)
                self.assertEqual(200, after_restart.status_code)
                self.assertEqual(completed, after_restart.json())
                duplicate = await client.post("/v1/tasks", headers=auth, json=payload)
                self.assertEqual(202, duplicate.status_code)
                self.assertEqual({"id": task_id, "status": "succeeded"}, duplicate.json())
            model.assert_not_called()
