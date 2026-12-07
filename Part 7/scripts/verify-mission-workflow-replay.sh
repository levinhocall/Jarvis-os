#!/usr/bin/env bash
# Provisions two inert, offline fixture apps on the isolated GitHub Actions emulator only.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true ]] || { echo "This test requires the isolated CI runner."; exit 1; }
sdk="${ANDROID_HOME:?Android SDK is required}"
adb="$sdk/platform-tools/adb"
tools="$sdk/build-tools/35.0.0"
android_jar="$sdk/platforms/android-36/android.jar"
[[ "$("$adb" get-serialno)" == emulator-* && "$("$adb" shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]

work="$(mktemp -d)"
service=com.jarvis.assistant/com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService
old_services="$("$adb" shell settings get secure enabled_accessibility_services | tr -d '\r')"
old_accessibility="$("$adb" shell settings get secure accessibility_enabled | tr -d '\r')"
restore_setting() {
  if [[ "$2" == null ]]; then "$adb" shell settings delete secure "$1"; else "$adb" shell settings put secure "$1" "$2"; fi
}
cleanup() {
  restore_setting enabled_accessibility_services "$old_services" >/dev/null 2>&1 || true
  restore_setting accessibility_enabled "$old_accessibility" >/dev/null 2>&1 || true
  for fixture in alpha beta; do "$adb" uninstall "com.example.jarvis.replay.$fixture" >/dev/null 2>&1 || true; done
  rm -rf -- "$work"
}
trap cleanup EXIT

mkdir -p "$work/classes" "$work/dex"
cat > "$work/FixtureActivity.java" <<'JAVA'
package com.example.jarvis.fixture;

public final class FixtureActivity extends android.app.Activity {
    @Override public void onCreate(android.os.Bundle savedState) {
        super.onCreate(savedState);
        android.widget.TextView label = new android.widget.TextView(this);
        label.setText(getPackageName());
        setContentView(label);
    }
}
JAVA
javac --release 8 -cp "$android_jar" -d "$work/classes" "$work/FixtureActivity.java"
"$tools/d8" --lib "$android_jar" --min-api 29 --output "$work/dex" \
  "$work/classes/com/example/jarvis/fixture/FixtureActivity.class"
for fixture in alpha beta; do
  cat > "$work/AndroidManifest.xml" <<XML
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.example.jarvis.replay.$fixture">
  <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="36"/>
  <application android:label="JARVIS replay $fixture">
    <activity android:name="com.example.jarvis.fixture.FixtureActivity" android:exported="true">
      <intent-filter>
        <action android:name="android.intent.action.MAIN"/>
        <category android:name="android.intent.category.LAUNCHER"/>
      </intent-filter>
    </activity>
  </application>
</manifest>
XML
  "$tools/aapt2" link -I "$android_jar" --manifest "$work/AndroidManifest.xml" -o "$work/raw-$fixture.apk"
  zip -qj "$work/raw-$fixture.apk" "$work/dex/classes.dex"
  "$tools/zipalign" -f 4 "$work/raw-$fixture.apk" "$work/aligned-$fixture.apk"
  "$tools/apksigner" sign --ks "${ANDROID_USER_HOME:-$HOME/.android}/debug.keystore" \
    --ks-pass pass:android --out "$work/$fixture.apk" "$work/aligned-$fixture.apk"
  "$adb" install -t "$work/$fixture.apk"
done
apk_root="$(git rev-parse --show-toplevel)/Part 7/app/build/outputs/apk"
"$adb" install -r -t "$apk_root/debug/app-debug.apk"
"$adb" install -r -t "$apk_root/androidTest/debug/app-debug-androidTest.apk"

# Clear the previous disposable fixture grant so each session creates a fresh
# settings transition, rather than rewriting a value Android already sees.
disconnect_fixture_service() {
  "$adb" shell settings put secure accessibility_enabled 0
  "$adb" shell settings delete secure enabled_accessibility_services
}

# Android restarts the target process at instrumentation startup, so reconnect the
# fixture service only after each test begins. Each run starts in a fresh process.
run_accessibility_case() {
  local method="$1" log="$work/$1.txt" test_pid result=0
  disconnect_fixture_service
  timeout 75 "$adb" shell am instrument -w -r \
    -e class "com.jarvis.assistant.ui.MissionWorkflowReviewInstrumentedTest#$method" \
    -e jarvisReplayFixture true com.jarvis.assistant.test/androidx.test.runner.AndroidJUnitRunner \
    >"$log" 2>&1 &
  test_pid=$!
  for attempt in $(seq 1 140); do
    if grep -Eq '^INSTRUMENTATION_STATUS_CODE: 1[[:space:]]*$' "$log"; then
      "$adb" shell settings put secure enabled_accessibility_services "$service"
      "$adb" shell settings put secure accessibility_enabled 1
      break
    fi
    kill -0 "$test_pid" 2>/dev/null || break
    sleep 0.1
  done
  wait "$test_pid" || result=$?
  cat "$log"
  if [[ "$result" -ne 0 ]] || ! grep -Fq 'OK (1 test)' "$log"; then
    echo "Accessibility service state after $method:"
    "$adb" shell dumpsys accessibility | grep -E 'Bound services|Binding services|Crashed services|JarvisAccessibilityService' || true
    return 1
  fi
  ! grep -Eq 'FAILURES|INSTRUMENTATION_FAILED|AssumptionFailure|INSTRUMENTATION_STATUS_CODE: -[234]' "$log"
}
run_accessibility_case explicitlyStartingSavedWorkflowVerifiesBothFixtureLaunches
run_accessibility_case losingAccessibilityDuringScreenWaitPreventsNextLaunch
run_accessibility_case identicalLabelInWrongAppDoesNotAdvanceWorkflow
run_accessibility_case unsupportedScrollDoesNotAdvanceWorkflow

# Independent instrumentation session: no app launches or accessibility grants.
# The test injects a synthetic in-flight result into the existing mission runner.
disconnect_fixture_service
cancel_log="$work/cancellation.txt"
timeout 75 "$adb" shell am instrument -w -r \
  -e class 'com.jarvis.assistant.ui.MissionWorkflowReviewInstrumentedTest#cancelButtonPreservesInFlightResultAndNeverDispatchesNextStep' \
  -e jarvisReplayFixture true com.jarvis.assistant.test/androidx.test.runner.AndroidJUnitRunner |
  tee "$cancel_log"
grep -Fq 'OK (1 test)' "$cancel_log"
! grep -Eq 'FAILURES|INSTRUMENTATION_FAILED|AssumptionFailure|INSTRUMENTATION_STATUS_CODE: -[234]' "$cancel_log"
