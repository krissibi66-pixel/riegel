#!/usr/bin/env bash
# Testet auf dem virtuellen Handy: Regeln, Sperren, Neustart, Update.
set -u
mkdir -p out; fail=0
R="adb shell am instrument -w"
run(){ $R -e class "app.riegel.E2E$1" app.riegel.test/androidx.test.runner.AndroidJUnitRunner | tee -a out/e2e.txt; }
grant(){ for p in POST_NOTIFICATIONS ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_BACKGROUND_LOCATION; do adb shell pm grant app.riegel android.permission.$p; done; adb shell appops set app.riegel GET_USAGE_STATS allow; }
adb shell settings put global window_animation_scale 1
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb install -r webprobe/build/outputs/apk/assistent/debug/webprobe-assistent-debug.apk
grant
adb logcat -c
if [ "${TELEFON:-}" = 1 ]; then
  # Dauertest: Telefon geht immer vor
  for i in 1 2 3 4 5; do run "#n_telefonImmer"; done
  adb logcat -d -b crash > out/crash.txt; adb pull /sdcard/Android/data/app.riegel/files out/bilder
  grep -c "^OK" out/e2e.txt | sed 's/$/ von 5 Durchgängen ohne Fehler/' | tee -a out/ergebnis.txt
  [ "$(grep -c '^OK' out/e2e.txt)" = 5 ]; exit
fi
for t in a_nachtUndStreak b_wecker c_guthaben d_vonHand e_joker e2_huerdeFuerZeiten f_entwurfUndNfc g_notfall h_sperrtWirklich i_bilder k_freierTag l_timerAmMorgen m_anzeige n_telefonImmer o_systemdienste p_assistent; do run "#$t"; done
adb logcat -d -b crash > out/crash.txt
adb pull /sdcard/Android/data/app.riegel/files out/bilder
grep -c "^OK" out/e2e.txt | sed 's/$/ von 16 Testgruppen bestanden/' | tee -a out/ergebnis.txt
[ "$(grep -c '^OK' out/e2e.txt)" = 16 ] || fail=1

# Zeitzone so wählen, dass es jetzt 01-02 Uhr nachts ist: echte automatische Sperre
h=$(date -u +%-H); off=$((1 - h)); [ $off -lt -12 ] && off=$((off + 24))
[ $off -ge 0 ] && tz="Etc/GMT-$off" || tz="Etc/GMT+$((-off))"
adb root; sleep 3; adb wait-for-device
adb shell settings put global auto_time_zone 0; adb shell cmd alarm set-timezone $tz; adb shell date
run "#z_vorbereiten"
on(){ adb shell settings put secure enabled_accessibility_services null; sleep 2; adb shell settings put secure enabled_accessibility_services app.riegel/app.riegel.BlockerService; adb shell settings put secure accessibility_enabled 1; }
on; sleep 4
target=$(adb shell run-as app.riegel cat files/ziel.txt)
n=0
blocked(){ n=$((n+1)); adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; adb shell input keyevent HOME; sleep 2; adb shell monkey -p "$target" -c android.intent.category.LAUNCHER 1 >/dev/null; for i in $(seq 20); do adb shell dumpsys activity activities | grep ResumedActivity | grep -q BlockedActivity && { sleep 5; adb exec-out screencap -p > out/echt$n.png; return 0; }; sleep 1; done; adb shell dumpsys activity activities | grep ResumedActivity; adb exec-out screencap -p > out/echt$n.png; adb shell settings get secure enabled_accessibility_services; adb shell dumpsys accessibility | grep -i riegel | head -5; return 1; }
check(){ if "${@:2}"; then echo "OK   $1" | tee -a out/ergebnis.txt; else echo "FEHLER $1" | tee -a out/ergebnis.txt; fail=1; fi; }
check "Automatische Sperre mit echter Uhr" blocked
adb reboot; sleep 10; adb wait-for-device
for i in $(seq 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done; sleep 25
adb shell date
# Das virtuelle Handy übernimmt beim Start die Zeitzone des Rechners
adb shell cmd alarm set-timezone $tz; sleep 3
check "Sperre nach Neustart" blocked
adb shell run-as app.riegel cat shared_prefs/riegel3.xml | tr -d '\r' | sort > out/vor.txt
adb install -r riegel-v4-test.apk
adb shell run-as app.riegel cat shared_prefs/riegel3.xml | tr -d '\r' | sort > out/nach.txt; diff out/vor.txt out/nach.txt > out/unterschied.txt || true
same(){ for k in cfg keys role secret since ready; do a=$(grep "name=\"$k\"" out/vor.txt); b=$(grep "name=\"$k\"" out/nach.txt); [ "$a" = "$b" ] || return 1; done; grep -q 'name="cfg"' out/vor.txt; }
same; check "Einstellungen bleiben beim Update erhalten" test $? = 0
sleep 5; check "Sperre nach dem Update" blocked
. ci/web.sh
# Update von der echten Vorversion: Der Sperrdienst muss eingeschaltet bleiben
adb uninstall app.riegel; adb install -r alt.apk; on; sleep 5
adb install -r riegel-v4-test.apk; sleep 8
dienst(){ adb shell settings get secure enabled_accessibility_services | grep -q riegel && adb shell dumpsys accessibility | grep -A3 -i "Bound services" | tee out/dienst.txt | grep -qi riegel; }
check "Sperrdienst bleibt beim Update von 3.3 eingeschaltet" dienst
adb logcat -d -b crash > out/crash2.txt; rm -f out/vor.txt out/nach.txt
[ "${KURZ:-}" = 1 ] || bash ci/timer.sh || fail=1
cat out/ergebnis.txt
exit $fail
