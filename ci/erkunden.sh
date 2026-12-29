#!/usr/bin/env bash
. ci/chrome.sh
mkdir -p out/bilder
top(){ adb shell dumpsys activity activities | grep -m1 ResumedActivity; }
snap(){ echo "== $1: $(top)"; adb exec-out screencap -p > out/bilder/$1.png; adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb shell cat /sdcard/u.xml | grep -o 'resource-id="com.android.chrome[^"]*"' | sort | uniq -c > out/ids_$1.txt; cat out/ids_$1.txt; }
start(){ adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n org.chromium.webapk.probe$1/org.chromium.webapk.probe.Opaque "${@:2}"; sleep 12; }
{
adb logcat -b events -c
start 1; start 1; snap a_start
adb shell input tap 500 1000; sleep 6; snap b_gleiches
adb shell input keyevent BACK; sleep 3; snap c_zurueck
adb shell input tap 500 1500; sleep 6; snap d_neues
adb shell input keyevent HOME; sleep 2; start 2; snap e_zwei
adb shell input keyevent HOME; sleep 2; adb shell input keyevent APP_SWITCH; sleep 3; adb exec-out screencap -p > out/bilder/f_verlauf.png; adb shell input tap 540 1100; sleep 5; snap g_verlauf
adb shell am start -a android.intent.action.VIEW -d http://localhost:8000/draussen.html com.android.chrome; sleep 8; snap h_normal
adb shell am force-stop com.android.chrome; start 1 --ez splash false; snap i_ohne
adb logcat -d -b events -v time | grep -E "wm_(on_resume|create_act|set_resumed)"
adb shell dumpsys usagestats | grep -E "ACTIVITY_RESUMED" | tail -40
} 2>&1 | tee out/ergebnis.txt
kill $web; exit 0
