#!/usr/bin/env bash
# Run only against the disposable Android emulator already prepared by runtime CI.
set -euo pipefail
umask 077
root="$(git rev-parse --show-toplevel)"
backend="$root/memory-backend"
adb="${ANDROID_HOME:?Android SDK is required}/platform-tools/adb"
[[ "$("$adb" get-serialno)" == emulator-* ]] || { echo "A disposable emulator is required."; exit 1; }
# Gradle's connected test task may remove the test package at teardown.
# Install this checkout's exact APK pair before invoking the runner directly.
app_dir="$root/Part 7/app/build/outputs/apk"
"$adb" install -r -t "$app_dir/debug/app-debug.apk"
"$adb" install -r -t "$app_dir/androidTest/debug/app-debug-androidTest.apk"
runner=com.jarvis.assistant.test/androidx.test.runner.AndroidJUnitRunner
"$adb" shell pm list instrumentation com.jarvis.assistant |
  grep -F "instrumentation:$runner (target=com.jarvis.assistant)"
work="$(mktemp -d)"
cleanup() {
  if [[ -n "${port:-}" ]]; then "$adb" reverse --remove "tcp:$port" >/dev/null 2>&1 || true; fi
  if [[ -n "${server:-}" ]]; then kill "$server" 2>/dev/null || true; wait "$server" 2>/dev/null || true; fi
  rm -rf -- "$work"
}
trap cleanup EXIT
openssl req -x509 -nodes -newkey rsa:2048 -days 1 -subj /CN=localhost \
  -addext 'subjectAltName=IP:127.0.0.1' -keyout "$work/key.pem" -out "$work/cert.pem" >/dev/null 2>&1
python3 -m venv "$work/venv"
py="$work/venv/bin/python"
"$py" -m pip install --disable-pip-version-check --quiet -r "$backend/requirements-test.txt" 'uvicorn==0.52.1'
export JARVIS_MEMORY_DATA="$work/db" JARVIS_MEMORY_REQUIRE_AUTH=1 JARVIS_MEMORY_SCOPE=android-smoke
export JARVIS_MEMORY_API_TOKEN="$("$py" -c 'import secrets; print(secrets.token_urlsafe(36))')"
PYTHONPATH="$backend" PYTHONDONTWRITEBYTECODE=1 "$py" - "$work" <<'PY' >"$work/server.log" 2>&1 &
from pathlib import Path
import socket
import sys
import uvicorn

root = Path(sys.argv[1])
with socket.socket() as listener:
    listener.bind(("127.0.0.1", 0))
    (root / "port").write_text(str(listener.getsockname()[1]))
    config = uvicorn.Config("app:app", ssl_keyfile=str(root / "key.pem"),
                            ssl_certfile=str(root / "cert.pem"), access_log=False,
                            lifespan="on", log_level="warning")
    uvicorn.Server(config).run(sockets=[listener])
PY
server=$!
for _ in $(seq 1 80); do
  if [[ -s "$work/port" ]]; then
    port="$(cat "$work/port")"
    if curl --noproxy '*' --cacert "$work/cert.pem" -fsS --max-time 1 \
       "https://127.0.0.1:$port/health" >"$work/health.json" 2>/dev/null; then
      break
    fi
  fi
  kill -0 "$server" 2>/dev/null || { cat "$work/server.log"; exit 1; }
  sleep 0.1
done
test -s "$work/health.json" || { cat "$work/server.log"; exit 1; }
"$adb" reverse "tcp:$port" "tcp:$port"
cert="$(openssl x509 -in "$work/cert.pem" -outform DER | base64 -w0)"
timeout 90 "$adb" shell am instrument -w -r \
  -e class com.jarvis.assistant.ui.PrivateTaskFlowInstrumentedTest \
  -e jarvisPrivateFixture true -e jarvisPrivateOrigin "https://127.0.0.1:$port" \
  -e jarvisPrivateCertificate "$cert" -e jarvisPrivateToken "$JARVIS_MEMORY_API_TOKEN" \
  "$runner" | tee "$work/instrumentation.txt"
grep -Fq 'OK (1 test)' "$work/instrumentation.txt"
! grep -Eq 'FAILURES|INSTRUMENTATION_FAILED|AssumptionFailure|INSTRUMENTATION_STATUS_CODE: -[34]' "$work/instrumentation.txt"
