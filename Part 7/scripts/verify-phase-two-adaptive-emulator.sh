#!/usr/bin/env bash
# Run from any directory on a fresh Android 16 emulator. No physical device/owner data.
set -euo pipefail
part7="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
adb="${ANDROID_HOME:?Configure ANDROID_HOME}/platform-tools/adb"
if [[ "$("$adb" shell getprop ro.kernel.qemu | tr -d '\r')" != 1 &&
      "$("$adb" shell getprop ro.boot.qemu | tr -d '\r')" != 1 ]]; then
  echo "Adaptive tests require a disposable Android Emulator." >&2
  exit 1
fi

previous_scale="$("$adb" shell settings get system font_scale | tr -d '\r')"
previous_ime="$("$adb" shell settings get secure show_ime_with_hard_keyboard | tr -d '\r')"
if [[ "$previous_ime" != null && "$previous_ime" != 0 && "$previous_ime" != 1 ]]; then
  echo "Cannot safely restore unknown show_ime_with_hard_keyboard value." >&2
  exit 1
fi
if [[ "$previous_scale" != null && ! "$previous_scale" =~ ^[0-9]+(\.[0-9]+)?$ ]]; then
  echo "Cannot safely restore unknown font_scale value." >&2
  exit 1
fi

restore_font_scale() {
  local status=$? current_scale
  trap - EXIT
  set +e
  if [[ "$previous_scale" == null ]]; then
    "$adb" shell settings delete system font_scale
  else
    "$adb" shell settings put system font_scale "$previous_scale"
  fi
  if [[ "$previous_ime" == null ]]; then
    "$adb" shell settings delete secure show_ime_with_hard_keyboard
  else
    "$adb" shell settings put secure show_ime_with_hard_keyboard "$previous_ime"
  fi
  current_scale="$("$adb" shell settings get system font_scale | tr -d '\r')"
  local current_ime
  current_ime="$("$adb" shell settings get secure show_ime_with_hard_keyboard | tr -d '\r')"
  if [[ "$current_scale" != "$previous_scale" || "$current_ime" != "$previous_ime" ]]; then
    echo "Failed to restore original emulator font or keyboard settings." >&2
    exit 1
  fi
  exit "$status"
}
trap restore_font_scale EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

"$adb" shell settings put secure show_ime_with_hard_keyboard 1
"$adb" shell settings put system font_scale 1.5
[[ "$("$adb" shell settings get system font_scale | tr -d '\r')" == "1.5" ]]
cd "$part7"
./gradlew :app:connectedDebugAndroidTest --no-daemon --stacktrace \
  -Pandroid.testInstrumentationRunnerArguments.class=com.jarvis.assistant.ui.PhaseTwoAdaptiveInstrumentedTest \
  -Pandroid.testInstrumentationRunnerArguments.phase2Adaptive=true
