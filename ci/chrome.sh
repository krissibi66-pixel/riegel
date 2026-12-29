#!/usr/bin/env bash
# Was macht ein echtes Chrome mit installierten Web-Apps?
set -u
python3 -m http.server 8000 --directory ci/web >/dev/null 2>&1 </dev/null &
web=$!; trap "kill $web 2>/dev/null" EXIT
adb root; sleep 3; adb wait-for-device; adb reverse tcp:8000 tcp:8000
adb shell dumpsys package com.android.chrome | grep versionName | head -1
adb shell "echo 'chrome --disable-fre --no-default-browser-check --no-first-run --skip-webapk-verification' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line"
adb shell am set-debug-app --persistent com.android.chrome; adb shell am force-stop com.android.chrome
adb shell pm grant com.android.chrome android.permission.POST_NOTIFICATIONS
adb install -r webprobe/build/outputs/apk/eins/debug/webprobe-eins-debug.apk
adb install -r webprobe/build/outputs/apk/zwei/debug/webprobe-zwei-debug.apk
# Öffnet eine Web-App so, wie es ihre Hülle tut: erst die Hülle, dann das Web-App-Fenster von Chrome
webapp(){
  [ $1 = 1 ] && u=http://localhost:8000/app/ || u=http://localhost:8000/zwei/
  adb shell am start -n org.chromium.webapk.probe$1/org.chromium.webapk.probe.Opaque >/dev/null; sleep 1
  adb shell am start -a android.intent.action.VIEW -d "webapp://webapk-org.chromium.webapk.probe$1" -n com.android.chrome/org.chromium.chrome.browser.webapps.${2:-SameTaskWebApkActivity} --es org.chromium.chrome.browser.webapp_url $u --ei org.chromium.chrome.browser.webapp_source 9 --es org.chromium.chrome.browser.webapk_package_name org.chromium.webapk.probe$1 >/dev/null
}
