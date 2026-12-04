import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import httpx

import app


class TaskSubmissionLimitTests(unittest.IsolatedAsyncioTestCase):
    async def test_bounded_stream_after_auth(self):
        cap = app.TASK_SUBMISSION_MAX_BYTES
        payload = b'{"kind":"local_health_check","request_key":"first"}'
        read_count = 0

        async def unreadable():
            self.fail("authentication and declared oversize should not read the body")
            yield b""

        async def oversized():
            nonlocal read_count
            for chunk in (payload, b" " * cap, b"not needed"):
                read_count += 1
                yield chunk

        async def exact_limit():
            yield payload
            yield b" " * (cap - len(payload))

        token = "a" * 32
        headers = {"Authorization": "Bearer " + token, "Content-Type": "application/json"}
        with tempfile.TemporaryDirectory() as tmp, patch.multiple(
            app, DATA_DIR=Path(tmp), API_TOKEN=token, DEFAULT_SCOPE="owner",
        ), patch.object(app, "task_queue_for_request", wraps=app.task_queue_for_request) as queue:
            async with httpx.AsyncClient(
                transport=httpx.ASGITransport(app=app.app), base_url="http://test",
            ) as client:
                no_auth = await client.post(
                    "/v1/tasks", headers={"Content-Length": str(cap + 1)}, content=unreadable(),
                )
                self.assertEqual(401, no_auth.status_code)
                over_declared = await client.post(
                    "/v1/tasks", headers={**headers, "Content-Length": str(cap + 1)}, content=unreadable(),
                )
                for response in (over_declared, await client.post(
                    "/v1/tasks", headers=headers, content=oversized(),
                ), await client.post(
                    "/v1/tasks", headers={**headers, "Content-Length": "1"}, content=oversized(),
                )):
                    self.assertEqual(413, response.status_code)
                    self.assertEqual({"detail": "Task submission is too large"}, response.json())
                self.assertEqual(4, read_count)
                queue.assert_not_called()

                created = await client.post("/v1/tasks", headers=headers, content=exact_limit())
                self.assertEqual(202, created.status_code)
                self.assertEqual("queued", created.json()["status"])
                self.assertEqual(200, (await client.get(
                    "/v1/tasks/" + created.json()["id"], headers=headers,
                )).status_code)
