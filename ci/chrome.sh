#!/usr/bin/env bash
# Was macht ein echtes Chrome mit installierten Web-Apps?
set -u
(cd ci/web && python3 -m http.server 8000 >/dev/null 2>&1 &)
adb root; sleep 3; adb wait-for-device; adb reverse tcp:8000 tcp:8000
adb shell dumpsys package com.android.chrome | grep versionName | head -1
adb shell "echo 'chrome --disable-fre --no-default-browser-check --no-first-run --skip-webapk-verification' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line"
adb shell am set-debug-app --persistent com.android.chrome; adb shell am force-stop com.android.chrome
adb shell pm grant com.android.chrome android.permission.POST_NOTIFICATIONS
adb install -r webprobe/build/outputs/apk/eins/debug/webprobe-eins-debug.apk
adb install -r webprobe/build/outputs/apk/zwei/debug/webprobe-zwei-debug.apk
