# JARVIS Personal Memory Backend

A self-hosted, single-owner personal memory service for JARVIS OS. It provides neural semantic embeddings using `sentence-transformers/all-MiniLM-L6-v2` (384 dimensions), cosine retrieval, durable SQLite storage, soft-delete propagation, and a small Mem0-style REST surface.

This is a **Mem0-compatible alternative**, not the official Mem0 Cloud service or a claim of full Mem0 API parity. It avoids external accounts and keeps the memory store under the owner's control.

## Run

Requires Docker with Compose. From this directory:

```bash
docker compose up -d --build
```

Check health and container state:

```bash
curl http://127.0.0.1:8765/health
docker compose ps
```

Compose now checks the `/health` endpoint every 30 seconds with a 20-minute startup grace period for the first neural-model download. The container restarts if its process exits; the health check reports process liveness, not dependency readiness but does not itself deploy the service to a public host.

By default the first embedding request loads the model and may download it. Set `JARVIS_EMBEDDING_WARMUP=true` to preload it during startup. `/health` never loads the model and reports `embedding_ready` and a nullable `embedding_dimension`. The SQLite database and model cache persist in named Docker volumes.

## Always-on VPS deployment

The repository now includes a systemd boot unit and a periodic unhealthy-container recovery timer. These files prepare the service for a Linux VPS; they do **not** provision a VPS or make it live until installed on a host.

On an Ubuntu/Debian VPS with Docker Engine and the Compose plugin installed:

```bash
sudo mkdir -p /opt/jarvis-memory
sudo cp -a memory-backend /opt/jarvis-memory/
sudo cp /opt/jarvis-memory/memory-backend/deploy/jarvis-memory.service /etc/systemd/system/
sudo cp /opt/jarvis-memory/memory-backend/deploy/jarvis-memory-health.service /etc/systemd/system/
sudo cp /opt/jarvis-memory/memory-backend/deploy/jarvis-memory-health.timer /etc/systemd/system/
sudo systemctl enable --now docker
sudo systemctl daemon-reload
sudo systemctl enable --now jarvis-memory.service
sudo systemctl enable --now jarvis-memory-health.timer
sudo systemctl status jarvis-memory.service
sudo systemctl status jarvis-memory-health.timer
docker compose -f /opt/jarvis-memory/memory-backend/docker-compose.yml ps
```

The container uses `restart: unless-stopped`, persistent Docker volumes, a startup grace period for the first embedding-model download, and a systemd timer that restarts the container if Docker reports it unhealthy. Backups of the named `jarvis-memory-data` volume should be scheduled separately.

The API binds to loopback only. For phone access, put a TLS reverse proxy on a private VPN/network in front of `127.0.0.1:8765`; do not expose port 8765 directly to the public internet. Set `JARVIS_MEMORY_SYNC_ENDPOINT` to that private HTTPS endpoint. The app has no login/account system and its sync client remains disabled. Keep any private deployment restricted at the network boundary as well.

A host, DNS/VPN route, TLS endpoint and actual installation are still required. No VPS has been provisioned or deployed from this repository session.

## Android integration — currently disabled

The current Android application keeps memories in its local Room/SQLCipher database. `MEMORY_SYNC_ENDPOINT` is intentionally blank, startup cancels legacy upload jobs, and `MemorySyncWorker` performs no network work. Setting `JARVIS_MEMORY_SYNC_ENDPOINT` does **not** enable sync in this revision. Legacy remote/Gemini embedding adapters also return explicitly named local deterministic vectors without reading credentials or contacting providers.

The Room schema retains stable sync IDs, acknowledgement fields and a cursor table from earlier work. These are not evidence of a working sync client. Optional bidirectional Android synchronization, consent controls, conflict review, deletion acknowledgement and integration/device tests remain unfinished. Remote data must never silently overwrite or erase local memories. Neural embeddings are implemented only by this standalone backend; Android hashing is not neural inference.

## Backend tests

Install the standalone test dependencies with `pip install -r requirements-test.txt`, then run the suite from this directory. These tests isolate neural inference and do not download or validate a model. The full `requirements.txt` remains necessary for production startup:

```bash
python -m unittest discover -s tests -v
```

## API

For sync clients, request `GET /v1/memories?user_id=jarvis-os-personal&limit=200&include_deleted=true`. Subsequent pages use both `updated_after` and `after_id` from `next_cursor`. The compound cursor prevents records sharing the same timestamp from being skipped. The endpoint includes `deleted_at` for tombstones when `include_deleted=true`.

- `POST /v1/embeddings` — batch neural embeddings
- `POST /v1/memories` — add/update a memory
- `POST /v1/memories/search` — neural semantic search
- `GET /v1/memories` — paginated list; supports `updated_after`, `after_id`, and `include_deleted=true` for tombstone-aware keyset sync
- `GET /v1/memories/{id}` — fetch
- `PUT /v1/memories/{id}` — update
- `DELETE /v1/memories/{id}` — soft delete
- `DELETE /v1/memories` — soft delete all in a scope
- `GET /health` — process liveness and whether embeddings are loaded
- `GET /v1/ready` — SQLite read readiness only (200/503; uses the private bearer token when configured). This does not start the embedding model or confirm worker readiness.

Example:

```bash
curl -X POST http://127.0.0.1:8765/v1/memories \
  -H 'Content-Type: application/json' \
  -d '{"user_id":"jarvis-os-personal","messages":[{"role":"user","content":"I prefer concise Hindi and English answers."}],"metadata":{"source":"jarvis-os"}}'

curl -X POST http://127.0.0.1:8765/v1/memories/search \
  -H 'Content-Type: application/json' \
  -d '{"user_id":"jarvis-os-personal","query":"What language style do I prefer?","limit":5}'
```

## Conditional writes and cursor safety

`POST /v1/memories` and `PUT /v1/memories/{id}` accept `expected_updated_at`. DELETE accepts the same optional query parameter. Set it to the exact version last read; a mismatch returns HTTP 409 without modifying the record or its search index. For POST, an empty string means create only. Keep the local version on conflict and ask the owner to reconcile; do not retry unconditionally. Legacy callers that omit the field retain unconditional behavior and do **not** gain conflict protection.

POST returns both the original `created_at` and current `updated_at`. Writes allocate monotonically increasing UTC timestamps under a SQLite write lock, including after clock rollback, so a saved keyset cursor does not skip a later write. Tombstones remain available through `include_deleted=true`. Restore of an older server database invalidates this guarantee and requires explicit full reconciliation; no Android restore protocol is claimed.

## Private API authentication

The default, loopback-only development mode can run without authentication for backwards compatibility. It must not be exposed on a public interface. For a private TLS deployment set `JARVIS_MEMORY_REQUIRE_AUTH=true` and supply a strong URL-safe secret of at least 32 characters via `JARVIS_MEMORY_API_TOKEN` in the deployment environment, not in Git or the APK. With a token configured, send it as `Authorization: Bearer …` to every `/v1/` endpoint. `/health` remains available for infrastructure checks. Startup refuses missing or invalid tokens when authentication is required.

A token authorizes one configured owner scope (`JARVIS_MEMORY_SCOPE`), not client-chosen partitions. This is not a multi-user login system and does not turn on Android sync. Existing installations with custom scope names should set their exact owner scope before enabling token mode. Use a private TLS connection and keep port 8765 off the public internet.

## Data and limitations

- Memory content and metadata are stored in SQLite; vectors are stored as normalized JSON arrays.
- Deletes are soft deletes so a future sync client can propagate deletion instead of resurrecting old memories.
- Semantic search uses a real pretrained neural embedding model; it is not a hand-authored synonym table or hash-vector approximation.
- This initial backend is a standalone service. JARVIS Android sync-client wiring, conflict resolution policy, and end-to-end phone/server sync validation are separate integration steps and must not be marked complete until exercised against a running instance.

## Durable local task foundation

With owner authentication configured, POST `/v1/tasks` with `kind: "local_health_check"` and a caller-generated `request_key`. The server returns a durable identifier; GET or DELETE `/v1/tasks/{id}` checks status or requests cancellation. A successful GET also reports the fixed result `database_reachable: true` after the worker reads the actual memory table. The worker currently runs only the built-in database health check. No arbitrary commands, uploaded code or network work is exposed. The Android workspace has an opt-in private-server diagnostic for this one job kind; full Dots integration and a deployed server are not yet verified. Queue leases survive process restart and fence stale results. Local ASGI tests are not evidence of a deployed backend.

### Local, verified database snapshots

Run `python3 deploy/backup_sqlite.py memory --data-dir /path/to/data --output /private/backups/memory-date.sqlite3`
as the local operator with database access. Use `tasks` instead of `memory` for the separate task database.
The destination directory must already exist, be owner-private (for example, mode 0700), and support
hard links. The script uses SQLite's online snapshot API, verifies integrity, and will not replace
an existing backup. The result is a private, unencrypted local file; protect it like the live data.
If backing up both files, run them separately; the files are not an atomic cross-database snapshot.
This script does not upload, schedule, or restore backups.

Before a recovery rehearsal, run
`python3 deploy/verify_snapshot.py tasks /private/backups/tasks-date.sqlite3`
(or `memory` for a memory snapshot). Use a stable, separately named owner-private backup
with no SQLite sidecars, never an active database. This read-only check verifies the
expected current schema and SQLite integrity. It does not authenticate backup origin,
restore files, or exercise a deployed service.

The task queue keeps completed, failed and cancelled jobs and their idempotency keys for at least
30 days after termination. Submitting a task may then prune up to 64 expired records for that owner.
Active jobs and personal memory records are not pruned. A pruned task no longer has a status and
reusing its key may create a new check.
