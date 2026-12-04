from __future__ import annotations

import asyncio
import hashlib
import hmac
import json
import os
import re
import sqlite3
import threading
import uuid
from contextlib import asynccontextmanager, closing, contextmanager, suppress
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Iterator

import numpy as np
from fastapi import APIRouter, FastAPI, HTTPException, Query, Request
from fastapi.responses import JSONResponse
from fastapi.routing import APIRoute
from pydantic import BaseModel, ConfigDict, Field
from starlette.requests import ClientDisconnect

from task_queue import JobKind, QueueCapacityExceeded, TaskQueue
from typing import TYPE_CHECKING

if TYPE_CHECKING:
    from sentence_transformers import SentenceTransformer

DATA_DIR = Path(os.getenv("JARVIS_MEMORY_DATA", "/data"))
DB_PATH = DATA_DIR / "memories.sqlite3"
MODEL_NAME = os.getenv("JARVIS_EMBEDDING_MODEL", "sentence-transformers/all-MiniLM-L6-v2")
DEFAULT_SCOPE = os.getenv("JARVIS_MEMORY_SCOPE", "jarvis-os-personal")
API_TOKEN = os.getenv("JARVIS_MEMORY_API_TOKEN", "")
REQUIRE_AUTH = os.getenv("JARVIS_MEMORY_REQUIRE_AUTH", "").lower() in {"1", "true", "yes"}
WARM_EMBEDDINGS_ON_STARTUP = os.getenv("JARVIS_EMBEDDING_WARMUP", "").lower() in {"1", "true", "yes"}
_model: SentenceTransformer | None = None
_model_lock = threading.Lock()


def now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


@contextmanager
def connect() -> Iterator[sqlite3.Connection]:
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    db = sqlite3.connect(DB_PATH, timeout=30)
    db.row_factory = sqlite3.Row
    db.execute("PRAGMA journal_mode=WAL")
    db.execute("PRAGMA foreign_keys=ON")
    try:
        with db:
            yield db
    finally:
        db.close()


def next_timestamp(db: sqlite3.Connection) -> str:
    """Called inside BEGIN IMMEDIATE: keyset cursors cannot miss clock rollback writes."""
    current = datetime.fromisoformat(now_iso()).astimezone(timezone.utc)
    previous = db.execute("SELECT MAX(updated_at) FROM memories").fetchone()[0]
    if previous:
        current = max(current, datetime.fromisoformat(previous).astimezone(timezone.utc) + timedelta(microseconds=1))
    return current.isoformat(timespec="microseconds")


def check_version(row: sqlite3.Row | None, expected: str | None) -> None:
    actual = row["updated_at"] if row is not None else ""
    if expected is not None and actual != expected:
        raise HTTPException(status_code=409, detail="Memory changed; reconcile before retrying")


def initialize() -> None:
    with connect() as db:
        db.execute("""
            CREATE TABLE IF NOT EXISTS memories (
                id TEXT PRIMARY KEY,
                scope TEXT NOT NULL,
                content TEXT NOT NULL,
                metadata_json TEXT NOT NULL DEFAULT '{}',
                embedding_json TEXT NOT NULL,
                content_hash TEXT NOT NULL,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                deleted_at TEXT
            )
        """)
        db.execute("CREATE INDEX IF NOT EXISTS idx_memories_scope_updated ON memories(scope, updated_at)")
        db.execute("CREATE INDEX IF NOT EXISTS idx_memories_updated ON memories(updated_at)")
        db.execute("CREATE INDEX IF NOT EXISTS idx_memories_scope_hash ON memories(scope, content_hash)")
        db.execute("""
            CREATE VIRTUAL TABLE IF NOT EXISTS memories_fts USING fts5(
                memory_id UNINDEXED, scope UNINDEXED, content,
                tokenize='unicode61'
            )
        """)


def model() -> SentenceTransformer:
    global _model
    if _model is None:
        with _model_lock:
            if _model is None:
                from sentence_transformers import SentenceTransformer

                _model = SentenceTransformer(MODEL_NAME, device=os.getenv("JARVIS_EMBEDDING_DEVICE", "cpu"))
    return _model


def embed(text: str) -> list[float]:
    vector = model().encode(text, normalize_embeddings=True, convert_to_numpy=True)
    return vector.astype(np.float32).tolist()


def scope_value(value: str | None) -> str:
    scope = (value or DEFAULT_SCOPE).strip()
    if not scope or len(scope) > 128:
        raise HTTPException(status_code=400, detail="Invalid memory scope")
    if API_TOKEN and scope != DEFAULT_SCOPE.strip():
        raise HTTPException(status_code=403, detail="Memory scope not authorized")
    return scope


class Message(BaseModel):
    role: str = "user"
    content: str = Field(min_length=1, max_length=20000)


class AddRequest(BaseModel):
    messages: list[Message] = Field(min_length=1, max_length=32)
    user_id: str | None = None
    agent_id: str | None = None
    metadata: dict[str, Any] = Field(default_factory=dict)
    memory_id: str | None = Field(default=None, min_length=1, max_length=128)
    # Empty string means create only; omit only for legacy unconditional writes.
    expected_updated_at: str | None = None


class SearchRequest(BaseModel):
    query: str = Field(min_length=1, max_length=4000)
    user_id: str | None = None
    agent_id: str | None = None
    limit: int = Field(default=10, ge=1, le=100)


class UpdateRequest(BaseModel):
    data: str = Field(min_length=1, max_length=20000)
    user_id: str | None = None
    metadata: dict[str, Any] | None = None
    expected_updated_at: str | None = None


def cosine(a: list[float], b: list[float]) -> float:
    left = np.asarray(a, dtype=np.float32)
    right = np.asarray(b, dtype=np.float32)
    if left.shape != right.shape or left.size == 0:
        return 0.0
    denom = float(np.linalg.norm(left) * np.linalg.norm(right))
    return float(np.dot(left, right) / denom) if denom else 0.0


@asynccontextmanager
async def lifespan(application: FastAPI):
    if (REQUIRE_AUTH or API_TOKEN) and (
        re.fullmatch(r"[A-Za-z0-9._~+/-]{32,1024}={0,8}", API_TOKEN) is None
    ):
        raise RuntimeError("Set a bearer-compatible memory API token with at least 32 characters")
    initialize()
    if WARM_EMBEDDINGS_ON_STARTUP:
        await asyncio.to_thread(model)
    queue = TaskQueue(DATA_DIR / "tasks.sqlite3") if API_TOKEN else None
    application.state.task_queue = queue
    worker = asyncio.create_task(serve_local_tasks(queue)) if queue is not None else None
    try:
        yield
    finally:
        application.state.task_queue = None
        if worker is not None:
            worker.cancel()
            with suppress(asyncio.CancelledError):
                await worker


app = FastAPI(title="JARVIS Personal Memory", version="1.0.0", lifespan=lifespan)


@app.middleware("http")
async def require_owner_token(request: Request, call_next):
    private_api = request.url.path.startswith("/v1/")
    if private_api and (REQUIRE_AUTH or API_TOKEN):
        scheme, _, supplied = request.headers.get("authorization", "").partition(" ")
        valid = bool(API_TOKEN) and scheme.lower() == "bearer" and hmac.compare_digest(
            supplied.encode("utf-8"), API_TOKEN.encode("utf-8"),
        )
        if not valid:
            return JSONResponse(
                {"detail": "Authentication required"}, status_code=401,
                headers={"WWW-Authenticate": "Bearer", "Cache-Control": "no-store"},
            )
    response = await call_next(request)
    if private_api:
        # Memory and task data are private, and diagnostic responses must not be stale.
        response.headers["Cache-Control"] = "no-store"
    return response


@app.get("/health")
def health() -> dict[str, Any]:
    loaded = _model
    return {
        "status": "ok",  # Process liveness; not a dependency readiness check.
        "model": MODEL_NAME,
        "embedding_ready": loaded is not None,
        "embedding_dimension": loaded.get_sentence_embedding_dimension() if loaded is not None else None,
    }



@app.get("/v1/ready", response_model=None)
def readiness() -> JSONResponse:
    """Read-only storage readiness; neither model nor worker readiness is implied."""
    try:
        # A missing database must fail readiness, not be created by a probe.
        uri = DB_PATH.resolve().as_uri() + "?mode=ro"
        with closing(sqlite3.connect(uri, uri=True, timeout=0.25)) as db:
            # The zero-row query validates required columns without returning memory content.
            db.execute("""SELECT id,scope,content,metadata_json,embedding_json,
                                 content_hash,created_at,updated_at,deleted_at FROM memories LIMIT 0""")
            db.execute("SELECT 1 FROM memories LIMIT 1").fetchone()
            db.execute("SELECT 1 FROM memories_fts LIMIT 1").fetchone()
    except (sqlite3.Error, OSError, ValueError, RuntimeError):
        return JSONResponse({"status": "not_ready", "storage_ready": False}, status_code=503)
    return JSONResponse({"status": "ready", "storage_ready": True})

def task_queue_for_request() -> TaskQueue:
    path = DATA_DIR / "tasks.sqlite3"
    initialized = getattr(app.state, "task_queue", None)
    # Direct callers/tests may intentionally operate without starting the ASGI lifespan.
    if initialized is not None and initialized.path == path:
        return initialized
    return TaskQueue(path)


def task_owner() -> str:
    if not API_TOKEN:
        raise HTTPException(status_code=503, detail="Configure authenticated private deployment to use tasks")
    owner = scope_value(None)
    if not re.fullmatch(r"[A-Za-z0-9_.:-]{1,128}", owner):
        raise HTTPException(status_code=503, detail="Configured owner scope is not valid for tasks")
    return owner


def run_one_local_task(queue: TaskQueue, owner: str) -> bool:
    lease = queue.claim(owner)
    if lease is None:
        return False
    if lease.kind != JobKind.LOCAL_HEALTH_CHECK:
        queue.finish(owner, lease, ok=False)
        return True
    try:
        with connect() as db:
            db.execute("SELECT 1 FROM memories LIMIT 1").fetchall()
    except sqlite3.OperationalError:
        queue.finish(owner, lease, ok=False, retryable=True)
    else:
        queue.finish(owner, lease, ok=True, database_reachable=True)
    return True


async def serve_local_tasks(queue: TaskQueue) -> None:
    while True:
        try:
            owner = task_owner()
            did_work = await asyncio.to_thread(run_one_local_task, queue, owner)
            await asyncio.sleep(0.05 if did_work else 0.5)
        except (sqlite3.OperationalError, HTTPException):
            await asyncio.sleep(1.0)


class SubmitTask(BaseModel):
    model_config = ConfigDict(extra="forbid")
    kind: JobKind
    request_key: str = Field(min_length=1, max_length=128, pattern=r"^[A-Za-z0-9_.:-]+$")


@contextmanager
def task_storage_operation():
    try:
        yield
    except sqlite3.OperationalError as error:
        code = getattr(error, "sqlite_errorcode", None)
        # Extended SQLite results retain the primary result in the low byte.
        if code is not None and (code & 0xFF) in (sqlite3.SQLITE_BUSY, sqlite3.SQLITE_LOCKED):
            raise HTTPException(
                status_code=503, detail="Task storage is temporarily busy",
                headers={"Retry-After": "1"},
            ) from None
        raise


TASK_SUBMISSION_MAX_BYTES = 4096


class BoundedTaskSubmissionRoute(APIRoute):
    def get_route_handler(self):
        handle = super().get_route_handler()

        async def bounded(request: Request):
            if not API_TOKEN:
                # Preserve the disabled deployment response without reading input.
                task_owner()
            too_large = HTTPException(status_code=413, detail="Task submission is too large")
            declared = request.headers.get("content-length", "").strip().lstrip("0")
            limit = str(TASK_SUBMISSION_MAX_BYTES)
            if declared.isascii() and declared.isdecimal() and (len(declared), declared) > (len(limit), limit):
                raise too_large

            body = bytearray()
            try:
                async for chunk in request.stream():
                    if len(chunk) > TASK_SUBMISSION_MAX_BYTES - len(body):
                        raise too_large
                    body.extend(chunk)
            except ClientDisconnect:
                raise HTTPException(status_code=400, detail="Incomplete task submission") from None
            bounded_body = bytes(body)

            async def receive():
                return {"type": "http.request", "body": bounded_body, "more_body": False}

            return await handle(Request(request.scope, receive))

        return bounded


task_submissions = APIRouter(route_class=BoundedTaskSubmissionRoute)


@task_submissions.post("/v1/tasks", status_code=202)
def submit_task(request: SubmitTask):
    owner = task_owner()
    with task_storage_operation():
        queue = task_queue_for_request()
        try:
            job_id = queue.enqueue(owner, request.request_key, request.kind)
        except QueueCapacityExceeded:
            raise HTTPException(status_code=429, detail="Task capacity reached") from None
        except ValueError:
            raise HTTPException(status_code=409, detail="Request identifier conflicts with an existing task") from None
        status = queue.status(owner, job_id)
    return {"id": job_id, "status": status}


app.include_router(task_submissions)


@app.get("/v1/tasks/{task_id}")
def get_task(task_id: str):
    owner = task_owner()
    if not re.fullmatch(r"[0-9a-f]{32}", task_id):
        raise HTTPException(status_code=404, detail="Task not found")
    with task_storage_operation():
        snapshot = task_queue_for_request().snapshot(owner, task_id)
    if snapshot is None:
        raise HTTPException(status_code=404, detail="Task not found")
    kind, status, database_reachable = snapshot
    result = {"database_reachable": True} if status == "succeeded" and database_reachable else None
    return {"id": task_id, "kind": kind.value, "status": status, "result": result}


@app.delete("/v1/tasks/{task_id}")
def cancel_task(task_id: str):
    owner = task_owner()
    if not re.fullmatch(r"[0-9a-f]{32}", task_id):
        raise HTTPException(status_code=404, detail="Task not found")
    with task_storage_operation():
        queue = task_queue_for_request()
        cancelled = queue.cancel(owner, task_id)
        status = queue.status(owner, task_id)
    if status is None:
        raise HTTPException(status_code=404, detail="Task not found")
    return {"id": task_id, "status": status, "cancelled": cancelled}


class EmbeddingRequest(BaseModel):
    text: str | None = Field(default=None, max_length=4000)
    texts: list[str] = Field(default_factory=list, max_length=64)


@app.post("/v1/embeddings")
def create_embeddings(request: EmbeddingRequest) -> dict[str, Any]:
    texts = [value.strip() for value in request.texts if value.strip()]
    if request.text and request.text.strip():
        texts = [request.text.strip()]
    if not texts:
        raise HTTPException(status_code=400, detail="At least one text is required")
    if any(len(value) > 4000 for value in texts):
        raise HTTPException(status_code=413, detail="Embedding input exceeds 4000 characters")
    vectors = model().encode(texts, normalize_embeddings=True, convert_to_numpy=True)
    return {
        "model": MODEL_NAME,
        "dimension": int(vectors.shape[1]),
        "embeddings": [vector.astype(np.float32).tolist() for vector in vectors],
    }

@app.post("/v1/memories")
def add_memory(request: AddRequest) -> dict[str, Any]:
    scope = scope_value(request.user_id or request.agent_id)
    content = "\n".join(m.content.strip() for m in request.messages if m.content.strip()).strip()
    if not content:
        raise HTTPException(status_code=400, detail="No memory content supplied")
    if len(content) > 20000:
        raise HTTPException(status_code=413, detail="Combined memory content exceeds 20000 characters")
    vector = embed(content)
    content_hash = hashlib.sha256(content.casefold().encode("utf-8")).hexdigest()
    memory_id = request.memory_id or str(uuid.uuid4())
    metadata = json.dumps(request.metadata, ensure_ascii=False)
    with connect() as db:
        db.execute("BEGIN IMMEDIATE")
        existing = db.execute("SELECT scope, updated_at FROM memories WHERE id=?", (memory_id,)).fetchone()
        if existing is not None and existing["scope"] != scope:
            raise HTTPException(status_code=409, detail="Memory identifier belongs to another scope")
        check_version(existing, request.expected_updated_at)
        timestamp = next_timestamp(db)
        db.execute("""
            INSERT INTO memories(id, scope, content, metadata_json, embedding_json, content_hash, created_at, updated_at, deleted_at)
            VALUES(?, ?, ?, ?, ?, ?, ?, ?, NULL)
            ON CONFLICT(id) DO UPDATE SET
                content=excluded.content,
                metadata_json=excluded.metadata_json,
                embedding_json=excluded.embedding_json,
                content_hash=excluded.content_hash,
                updated_at=excluded.updated_at,
                deleted_at=NULL
            WHERE memories.scope=excluded.scope
        """, (memory_id, scope, content, metadata, json.dumps(vector), content_hash, timestamp, timestamp))
        row = db.execute("SELECT scope, created_at FROM memories WHERE id=?", (memory_id,)).fetchone()
        if row is None or row["scope"] != scope:
            raise HTTPException(status_code=409, detail="Memory identifier belongs to another scope")
        db.execute("DELETE FROM memories_fts WHERE memory_id=?", (memory_id,))
        db.execute("INSERT INTO memories_fts(memory_id, scope, content) VALUES(?, ?, ?)", (memory_id, scope, content))
    return {"id": memory_id, "memory": content, "event": "ADD", "user_id": scope, "created_at": row["created_at"], "updated_at": timestamp}


@app.post("/v1/memories/search")
def search_memories(request: SearchRequest) -> dict[str, Any]:
    scope = scope_value(request.user_id or request.agent_id)
    query_vector = embed(request.query)
    with connect() as db:
        rows = db.execute(
            "SELECT * FROM memories WHERE scope=? AND deleted_at IS NULL",
            (scope,)
        ).fetchall()
    scored = []
    for row in rows:
        try:
            vector = json.loads(row["embedding_json"])
            score = cosine(query_vector, vector)
        except (ValueError, TypeError, json.JSONDecodeError):
            score = 0.0
        if score > 0:
            scored.append({
                "id": row["id"],
                "memory": row["content"],
                "metadata": json.loads(row["metadata_json"]),
                "score": score,
                "created_at": row["created_at"],
                "updated_at": row["updated_at"],
            })
    scored.sort(key=lambda item: item["score"], reverse=True)
    return {"results": scored[:request.limit], "user_id": scope, "model": MODEL_NAME}


@app.get("/v1/memories")
def list_memories(
    user_id: str | None = Query(default=None),
    agent_id: str | None = Query(default=None),
    limit: int = Query(default=100, ge=1, le=500),
    offset: int = Query(default=0, ge=0),
    updated_after: str | None = Query(default=None),
    after_id: str | None = Query(default=None),
    include_deleted: bool = Query(default=False),
) -> dict[str, Any]:
    """Stable keyset pagination; deleted rows remain visible to sync clients."""
    scope = scope_value(user_id or agent_id)
    sql = "SELECT id, content, metadata_json, created_at, updated_at, deleted_at FROM memories WHERE scope=?"
    args: list[Any] = [scope]
    if not include_deleted:
        sql += " AND deleted_at IS NULL"
    if updated_after:
        if after_id:
            sql += " AND (updated_at>? OR (updated_at=? AND id>?))"
            args.extend([updated_after, updated_after, after_id])
        else:
            sql += " AND updated_at>?"
            args.append(updated_after)
    sql += " ORDER BY updated_at ASC, id ASC LIMIT ? OFFSET ?"
    args.extend([limit, offset])
    with connect() as db:
        rows = db.execute(sql, args).fetchall()
    results = [{
        "id": row["id"],
        "memory": row["content"],
        "metadata": json.loads(row["metadata_json"]),
        "created_at": row["created_at"],
        "updated_at": row["updated_at"],
        "deleted_at": row["deleted_at"],
    } for row in rows]
    last = rows[-1] if rows else None
    return {
        "results": results,
        "user_id": scope,
        "limit": limit,
        "offset": offset,
        "next_cursor": {
            "updated_at": last["updated_at"],
            "id": last["id"],
        } if last else None,
    }


@app.get("/v1/memories/{memory_id}")
def get_memory(memory_id: str, user_id: str | None = Query(default=None)) -> dict[str, Any]:
    scope = scope_value(user_id)
    with connect() as db:
        row = db.execute(
            "SELECT * FROM memories WHERE id=? AND scope=? AND deleted_at IS NULL",
            (memory_id, scope)
        ).fetchone()
    if row is None:
        raise HTTPException(status_code=404, detail="Memory not found")
    return {
        "id": row["id"],
        "memory": row["content"],
        "metadata": json.loads(row["metadata_json"]),
        "created_at": row["created_at"],
        "updated_at": row["updated_at"],
    }


@app.put("/v1/memories/{memory_id}")
def update_memory(memory_id: str, request: UpdateRequest) -> dict[str, Any]:
    scope = scope_value(request.user_id)
    if not request.data.strip():
        raise HTTPException(status_code=400, detail="No memory content supplied")
    vector = embed(request.data)
    content_hash = hashlib.sha256(request.data.casefold().encode("utf-8")).hexdigest()
    with connect() as db:
        db.execute("BEGIN IMMEDIATE")
        row = db.execute("SELECT metadata_json, updated_at FROM memories WHERE id=? AND scope=? AND deleted_at IS NULL", (memory_id, scope)).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="Memory not found")
        check_version(row, request.expected_updated_at)
        timestamp = next_timestamp(db)
        metadata = request.metadata if request.metadata is not None else json.loads(row["metadata_json"])
        db.execute("""
            UPDATE memories SET content=?, metadata_json=?, embedding_json=?, content_hash=?, updated_at=?
            WHERE id=? AND scope=?
        """, (request.data, json.dumps(metadata, ensure_ascii=False), json.dumps(vector), content_hash, timestamp, memory_id, scope))
        db.execute("DELETE FROM memories_fts WHERE memory_id=?", (memory_id,))
        db.execute("INSERT INTO memories_fts(memory_id, scope, content) VALUES(?, ?, ?)", (memory_id, scope, request.data))
    return {"id": memory_id, "memory": request.data, "event": "UPDATE", "updated_at": timestamp}


@app.delete("/v1/memories/{memory_id}")
def delete_memory(
    memory_id: str, user_id: str = Query(...), expected_updated_at: str | None = None
) -> dict[str, Any]:
    scope = scope_value(user_id)
    with connect() as db:
        db.execute("BEGIN IMMEDIATE")
        row = db.execute("SELECT updated_at FROM memories WHERE id=? AND scope=?", (memory_id, scope)).fetchone()
        check_version(row, expected_updated_at)
        timestamp = next_timestamp(db)
        cursor = db.execute(
            "UPDATE memories SET deleted_at=?, updated_at=? WHERE id=? AND scope=? AND deleted_at IS NULL",
            (timestamp, timestamp, memory_id, scope)
        )
        if cursor.rowcount > 0:
            db.execute("DELETE FROM memories_fts WHERE memory_id=? AND scope=?", (memory_id, scope))
    if cursor.rowcount == 0:
        raise HTTPException(status_code=404, detail="Memory not found")
    return {"id": memory_id, "event": "DELETE", "deleted_at": timestamp}


@app.delete("/v1/memories")
def clear_memories(user_id: str = Query(...)) -> dict[str, Any]:
    scope = scope_value(user_id)
    with connect() as db:
        db.execute("BEGIN IMMEDIATE")
        timestamp = next_timestamp(db)
        cursor = db.execute(
            "UPDATE memories SET deleted_at=?, updated_at=? WHERE scope=? AND deleted_at IS NULL",
            (timestamp, timestamp, scope)
        )
        db.execute("DELETE FROM memories_fts WHERE scope=?", (scope,))
    return {"deleted": cursor.rowcount, "event": "DELETE_ALL", "user_id": scope, "deleted_at": timestamp}
