import json
import sqlite3
import tempfile
import unittest
from contextlib import closing
from pathlib import Path
from unittest.mock import patch

import httpx

import app


class StorageReadinessTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        root = Path(temp.name)
        self.path = root / "memory #test.sqlite3"
        settings = patch.multiple(app, DATA_DIR=root, DB_PATH=self.path)
        settings.start()
        self.addCleanup(settings.stop)
        embedding_model = patch.object(app, "model", side_effect=AssertionError("Probe loaded the model"))
        embedding_model.start()
        self.addCleanup(embedding_model.stop)

    def probe(self, expected_code, ready):
        response = app.readiness()
        self.assertEqual(expected_code, response.status_code)
        self.assertEqual({"status": "ready" if ready else "not_ready", "storage_ready": ready},
                         json.loads(response.body))

    def test_ready_after_actual_sqlite_schema_initialized(self):
        app.initialize()
        self.probe(200, True)

    def test_missing_storage_does_not_create_database(self):
        self.probe(503, False)
        self.assertFalse(self.path.exists())

    def test_wrong_schema_and_corrupt_storage_are_not_ready(self):
        with closing(sqlite3.connect(self.path)) as db, db:
            db.execute("CREATE TABLE memories (id TEXT)")
        self.probe(503, False)
        self.path.write_bytes(b"not a database")
        self.probe(503, False)
        self.assertEqual(b"not a database", self.path.read_bytes())


class ReadinessAuthTest(unittest.IsolatedAsyncioTestCase):
    async def test_readiness_inherits_bearer_auth_without_affecting_liveness(self):
        with tempfile.TemporaryDirectory() as directory, patch.multiple(
            app, DATA_DIR=Path(directory), DB_PATH=Path(directory) / "memories.sqlite3",
            API_TOKEN="x" * 32, REQUIRE_AUTH=True,
        ):
            app.initialize()
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app.app), base_url="http://test") as client:
                self.assertEqual(200, (await client.get("/health")).status_code)
                self.assertEqual(401, (await client.get("/v1/ready")).status_code)
                reply = await client.get("/v1/ready", headers={"Authorization": f"Bearer {app.API_TOKEN}"})
                self.assertEqual(200, reply.status_code)
                self.assertEqual({"status": "ready", "storage_ready": True}, reply.json())

    async def test_locked_storage_degrades_only_readiness_and_recovers(self):
        token = "r" * 32
        with tempfile.TemporaryDirectory() as directory, patch.multiple(
            app, DATA_DIR=Path(directory), DB_PATH=Path(directory) / "private #readiness.sqlite3",
            API_TOKEN=token, REQUIRE_AUTH=True, _model=None,
        ), patch.object(app, "model", side_effect=AssertionError("Probe loaded the model")) as model:
            app.initialize()
            with closing(sqlite3.connect(app.DB_PATH)) as holder:
                self.assertEqual(("delete",), holder.execute("PRAGMA journal_mode=DELETE").fetchone())
                holder.execute("BEGIN EXCLUSIVE")
                async with httpx.AsyncClient(
                    transport=httpx.ASGITransport(app=app.app), base_url="http://test",
                ) as client:
                    live = await client.get("/health")
                    self.assertEqual(200, live.status_code)
                    self.assertNotIn("Cache-Control", live.headers)
                    self.assertEqual("ok", live.json()["status"])
                    self.assertIs(live.json()["embedding_ready"], False)
                    self.assertIsNone(live.json()["embedding_dimension"])

                    rejected = await client.get("/v1/ready")
                    self.assertEqual(401, rejected.status_code)
                    self.assertEqual("Bearer", rejected.headers["WWW-Authenticate"])
                    self.assertEqual("no-store", rejected.headers["Cache-Control"])
                    auth = {"Authorization": f"Bearer {token}"}
                    unavailable = await client.get("/v1/ready", headers=auth)
                    self.assertEqual(503, unavailable.status_code)
                    self.assertEqual("no-store", unavailable.headers["Cache-Control"])
                    self.assertEqual({"status": "not_ready", "storage_ready": False}, unavailable.json())

                    holder.rollback()
                    recovered = await client.get("/v1/ready", headers=auth)
                    self.assertEqual(200, recovered.status_code)
                    self.assertEqual("no-store", recovered.headers["Cache-Control"])
                    self.assertEqual({"status": "ready", "storage_ready": True}, recovered.json())
            model.assert_not_called()
