"""Private task-state storage only. Callers must supply a trusted owner ID.
No runner, routes, authentication, external calls, or arbitrary payloads.
"""
from contextlib import contextmanager
from dataclasses import dataclass
from enum import Enum
import re
import sqlite3
import time
import uuid


class JobKind(str, Enum):
    LOCAL_HEALTH_CHECK = "local_health_check"


@dataclass(frozen=True)
class Lease:
    job_id: str
    kind: JobKind
    token: str
    attempt: int


class QueueCapacityExceeded(ValueError):
    pass


class TaskQueue:
    MAX_TASKS_PER_OWNER = 2_000
    MAX_ATTEMPTS = 3
    LEASE_SECONDS = 60

    def __init__(self, path, clock=time.time):
        self.path, self.clock = path, clock
        with self._db() as db:
            db.execute("""CREATE TABLE IF NOT EXISTS local_task_queue (
                id TEXT PRIMARY KEY, owner TEXT NOT NULL, request_key TEXT NOT NULL,
                kind TEXT NOT NULL, status TEXT NOT NULL, attempts INTEGER NOT NULL DEFAULT 0,
                token TEXT, expiry REAL, created REAL NOT NULL, UNIQUE(owner, request_key))""")
            db.execute("""CREATE INDEX IF NOT EXISTS local_task_queue_owner_status
                       ON local_task_queue(owner, status, created, id)""")

    @contextmanager
    def _db(self):
        db = sqlite3.connect(self.path, timeout=5, isolation_level="IMMEDIATE")
        try:
            with db:
                yield db
        finally:
            db.close()

    @staticmethod
    def _label(value):
        if not isinstance(value, str) or not re.fullmatch(r"[A-Za-z0-9_.:-]{1,128}", value):
            raise ValueError("Invalid owner or request key")

    def enqueue(self, owner, key, kind):
        self._label(owner)
        self._label(key)
        if not isinstance(kind, JobKind):
            raise ValueError("Unsupported task kind")
        with self._db() as db:
            db.execute("BEGIN IMMEDIATE")
            existing = db.execute(
                "SELECT id,kind FROM local_task_queue WHERE owner=? AND request_key=?", (owner, key)
            ).fetchone()
            if existing is not None:
                job_id, stored_kind = existing
                if stored_kind != kind.value:
                    raise ValueError("Request key cannot be reused for another kind")
                return job_id
            count = db.execute("SELECT count(*) FROM local_task_queue WHERE owner=?", (owner,)).fetchone()[0]
            if count >= self.MAX_TASKS_PER_OWNER:
                raise QueueCapacityExceeded("Task storage is at capacity")
            job_id = uuid.uuid4().hex
            db.execute("""INSERT INTO local_task_queue(id,owner,request_key,kind,status,created)
                          VALUES (?,?,?,?,'queued',?)""",
                       (job_id, owner, key, kind.value, self.clock()))
            return job_id

    def claim(self, owner):
        self._label(owner)
        with self._db() as db:
            db.execute("BEGIN IMMEDIATE")
            now = self.clock()
            # Reconcile expired leases before selecting the next task.
            db.execute("""UPDATE local_task_queue SET status=CASE WHEN attempts>=? THEN 'failed'
                          ELSE 'queued' END,token=NULL,expiry=NULL
                          WHERE owner=? AND status='running' AND expiry<=?""",
                       (self.MAX_ATTEMPTS, owner, now))
            row = db.execute("""SELECT id,kind,attempts FROM local_task_queue
                                 WHERE owner=? AND status='queued' ORDER BY created,id LIMIT 1""",
                             (owner,)).fetchone()
            if row is None:
                return None
            job_id, raw_kind, attempts = row
            kind = JobKind(raw_kind)
            token = uuid.uuid4().hex
            db.execute("""UPDATE local_task_queue SET status='running',attempts=attempts+1,token=?,expiry=?
                          WHERE owner=? AND id=?""", (token, now + self.LEASE_SECONDS, owner, job_id))
            return Lease(job_id, kind, token, attempts + 1)

    def finish(self, owner, lease: Lease, *, ok: bool, retryable: bool = False):
        self._label(owner)
        if not isinstance(lease, Lease) or not isinstance(ok, bool) or not isinstance(retryable, bool):
            raise ValueError("Invalid result or lease")
        with self._db() as db:
            db.execute("BEGIN IMMEDIATE")
            # Only a current, unexpired lease may finish; cancellation fences old workers.
            return db.execute("""UPDATE local_task_queue SET status=CASE WHEN ? THEN 'succeeded'
                          WHEN ? AND attempts<? THEN 'queued' ELSE 'failed' END,token=NULL,expiry=NULL
                          WHERE owner=? AND id=? AND status='running' AND token=? AND expiry>?""",
                       (ok, retryable, self.MAX_ATTEMPTS, owner, lease.job_id, lease.token, self.clock())
                              ).rowcount == 1

    def cancel(self, owner, job_id):
        self._label(owner)
        with self._db() as db:
            return db.execute("""UPDATE local_task_queue SET status='cancelled',token=NULL,expiry=NULL
                         WHERE owner=? AND id=? AND status IN ('queued','running')""",
                              (owner, job_id)).rowcount == 1

    def status(self, owner, job_id):
        self._label(owner)
        with self._db() as db:
            row = db.execute("SELECT status FROM local_task_queue WHERE owner=? AND id=?",
                             (owner, job_id)).fetchone()
            return row[0] if row else None
