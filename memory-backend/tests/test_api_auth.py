import unittest
from unittest.mock import patch

import httpx

import app as memory


class MemoryAuthTests(unittest.IsolatedAsyncioTestCase):
    async def test_requires_bearer_before_dispatching_protected_requests(self):
        authorized = "t" * 40
        transport = httpx.ASGITransport(app=memory.app)
        async with httpx.AsyncClient(transport=transport, base_url="http://test") as client:
            with patch.object(memory, "API_TOKEN", authorized), patch.object(memory, "DEFAULT_SCOPE", "owner"):
                no_auth = await client.get("/v1/memories")
                wrong = await client.get("/v1/memories", headers={"Authorization": "Bearer x"})
                cross_scope = await client.get(
                    "/v1/memories?user_id=another", headers={"Authorization": f"Bearer {authorized}"},
                )
                verified = await client.post(
                    "/v1/embeddings", json={}, headers={"Authorization": f"Bearer {authorized}"},
                )
        self.assertEqual(401, no_auth.status_code)
        self.assertEqual("Bearer", no_auth.headers["www-authenticate"])
        self.assertEqual(401, wrong.status_code)
        self.assertEqual(403, cross_scope.status_code)
        self.assertEqual(400, verified.status_code)  # Reached normal validation, no model/download.
        self.assertNotIn(authorized, no_auth.text + wrong.text)

    async def test_required_mode_fails_closed_without_token(self):
        transport = httpx.ASGITransport(app=memory.app)
        async with httpx.AsyncClient(transport=transport, base_url="http://test") as client:
            with patch.object(memory, "API_TOKEN", ""), patch.object(memory, "REQUIRE_AUTH", True):
                denied = await client.get("/v1/memories")
        self.assertEqual(401, denied.status_code)
