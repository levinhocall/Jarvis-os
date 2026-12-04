#!/usr/bin/env bash
# Changes only the viewport of a disposable Android emulator.
set -euo pipefail
part7="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
adb="${ANDROID_HOME:?Configure ANDROID_HOME}/platform-tools/adb"
if [[ "$("$adb" shell getprop ro.kernel.qemu | tr -d '\r')" != 1 &&
      "$("$adb" shell getprop ro.boot.qemu | tr -d '\r')" != 1 ]]; then
  echo "Wide viewport verification requires a disposable Android Emulator." >&2
  exit 1
fi
previous_size="$("$adb" shell wm size | tr -d '\r')"
previous_density="$("$adb" shell wm density | tr -d '\r')"
if [[ ! "$previous_size" =~ ^Physical\ size:\ [0-9]+x[0-9]+$ ||
      ! "$previous_density" =~ ^Physical\ density:\ [0-9]+$ ]]; then
  echo "Refusing to replace a preconfigured viewport override." >&2
  exit 1
fi
restore_viewport() {
  local status=$?
  trap - EXIT
  local restored=0
  "$adb" shell wm size reset || restored=1
  "$adb" shell wm density reset || restored=1
  [[ "$("$adb" shell wm size | tr -d '\r')" == "$previous_size" ]] || restored=1
  [[ "$("$adb" shell wm density | tr -d '\r')" == "$previous_density" ]] || restored=1
  if [[ "$restored" != 0 ]]; then
    echo "Could not restore the original emulator viewport." >&2
    exit 1
  fi
  exit "$status"
}
trap restore_viewport EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
"$adb" shell wm density 120
"$adb" shell wm size 1000x1350
cd "$part7"
./gradlew :app:connectedDebugAndroidTest --no-daemon --stacktrace \
  -Pandroid.testInstrumentationRunnerArguments.class=com.jarvis.assistant.ui.PhaseTwoEvidenceInstrumentedTest \
  -Pandroid.testInstrumentationRunnerArguments.phase2WideEvidence=true
