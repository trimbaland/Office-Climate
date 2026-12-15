#!/usr/bin/env bash
# Runtime A/B on the emulator. Control (coroutines 1.10.2) is EXPECTED to fail; real build MUST pass.
set -uo pipefail
R=app/build/outputs/androidTest-results/connected
adb logcat -c || true
gradle --no-daemon :app:connectedDebugAndroidTest -PocCoroutines=1.10.2; echo "control exit $?"
mkdir -p "$RUNNER_TEMP/ab/control" && cp -r $R/. "$RUNNER_TEMP/ab/control/" 2>/dev/null || true
adb logcat -d | grep -E 'NoSuchMethodError|OC-NONFATAL|AndroidRuntime' | head -60 > "$RUNNER_TEMP/ab/control-logcat.txt" || true
rm -rf $R
adb logcat -c || true
gradle --no-daemon :app:connectedDebugAndroidTest; status=$?
mkdir -p "$RUNNER_TEMP/ab/real" && cp -r $R/. "$RUNNER_TEMP/ab/real/" 2>/dev/null || true
adb logcat -d | grep -E 'NoSuchMethodError|OC-NONFATAL|AndroidRuntime|OC-GMS' | head -60 > "$RUNNER_TEMP/ab/real-logcat.txt" || true
adb shell dumpsys package com.google.android.gms | grep -m1 versionName > "$RUNNER_TEMP/ab/emulator-gms.txt" || true
exit $status
