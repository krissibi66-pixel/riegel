#!/usr/bin/env bash
# Timer mit echter Zeit: App weg, Prozess beendet, Stromsparen, Neustart, verstellte Uhr.
set -u; fail=0
say(){ echo "$1" | tee -a out/ergebnis.txt; }
p(){ adb shell am broadcast -n app.riegel/.Probe --es cmd "$1" | grep -o 'data=".*"' | tee -a out/timer.txt; }
field(){ echo "$1" | grep -o "$2=[^ \"]*" | cut -d= -f2; }
near(){ [ -n "$2" ] && [ "$2" != null ] && d=$(($2 - $3)) && [ ${d#-} -le "$4" ] && say "OK   $1 (Rest $2 s, erwartet $3 s)" || { say "FEHLER $1 (Rest $2, erwartet $3)"; fail=1; }; }
want(){ case "$2" in *"$3"*) say "OK   $1";; *) say "FEHLER $1: $2"; fail=1;; esac; }
host(){ date +%s; }
on(){ adb shell settings put secure enabled_accessibility_services null; sleep 2; adb shell settings put secure enabled_accessibility_services app.riegel/app.riegel.BlockerService; adb shell settings put secure accessibility_enabled 1; sleep 3; }
boot(){ adb reboot; sleep 10; adb wait-for-device; for i in $(seq 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done; sleep 25; adb root >/dev/null; sleep 3; adb wait-for-device; adb shell cmd alarm set-timezone $tz; sleep 3; }
adb root >/dev/null; sleep 3; adb wait-for-device
# Die normale Testversion ohne erhöhte Nummer passt hier auch: gleiche Regeln
h=$(date -u +%-H); off=$((8 - h)); [ $off -lt -12 ] && off=$((off + 24)); [ $off -gt 14 ] && off=$((off - 24))
[ $off -ge 0 ] && tz="Etc/GMT-$off" || tz="Etc/GMT+$((-off))"
adb shell settings put global auto_time 0; adb shell settings put global auto_time_zone 0; adb shell cmd alarm set-timezone $tz; adb shell date
adb shell pm grant app.riegel android.permission.POST_NOTIFICATIONS
on

say "-- Neustart und verstellte Uhr"
p prep >/dev/null; r=$(p tap); t0=$(host); want "Erster Tipp startet den Timer" "$r" TIMER
sleep 40; boot
r=$(p s); near "Restzeit nach Neustart" "$(field "$r" wait)" $((1200 - $(host) + t0)) 8
adb shell dumpsys notification --noredact | grep -q "Timer läuft" && say "OK   Restzeit steht nach dem Neustart als Benachrichtigung da" || { say "FEHLER Benachrichtigung nach Neustart"; fail=1; }
now=$(host); adb shell cmd alarm set-time $(((now + 10800) * 1000)); sleep 4; adb shell date
r=$(p s); near "Uhr 3 Stunden vor" "$(field "$r" wait)" $((1200 - $(host) + t0)) 8
now=$(host); adb shell cmd alarm set-time $(((now - 18000) * 1000)); sleep 4; adb shell date
r=$(p s); near "Uhr 5 Stunden zurück" "$(field "$r" wait)" $((1200 - $(host) + t0)) 8
boot; adb shell date
r=$(p s); near "Neustart nach verstellter Uhr" "$(field "$r" wait)" $((1200 - $(host) + t0)) 45
adb shell cmd alarm set-time $(($(host) * 1000)); sleep 3
r=$(p s); near "Uhr wieder richtig" "$(field "$r" wait)" $((1200 - $(host) + t0)) 45

say "-- 20 echte Minuten: App weggewischt, Prozess beendet, Stromsparen, Bildschirm aus"
p prep >/dev/null; r=$(p tap); t0=$(host); want "Timer gestartet" "$r" TIMER
adb shell am start -n app.riegel/.MainActivity >/dev/null; sleep 4; adb exec-out screencap -p > out/timer1.png
task=$(adb shell am stack list | grep app.riegel/ | grep -o 'taskId=[0-9]*' | head -1 | cut -d= -f2)
adb shell am stack remove $task; sleep 2
adb shell am stack list | grep -q "app.riegel/app.riegel.MainActivity" && { say "FEHLER App noch in der Übersicht"; fail=1; } || say "OK   App aus der Übersicht gewischt"
pid=$(adb shell pidof app.riegel | tr -d '\r'); adb shell kill -9 $pid; sleep 3; say "     Prozess $pid beendet, jetzt: $(adb shell pidof app.riegel | tr -d '\r')"
adb shell cmd notification 2>/dev/null >/dev/null; adb shell cmd statusbar expand-notifications; sleep 2; adb exec-out screencap -p > out/timer2.png; adb shell cmd statusbar collapse
adb shell dumpsys battery unplug; adb shell settings put global low_power 1; adb shell input keyevent SLEEP; sleep 2; adb shell dumpsys deviceidle force-idle
sleep $((750 - $(host) + t0)); r=$(p tap); want "Zu früher Tipp wird abgelehnt" "$r" EARLY; near "Timer läuft danach normal weiter" "$(field "$r" wait)" $((1200 - $(host) + t0)) 5
adb shell dumpsys deviceidle force-idle >/dev/null
sleep $((1185 - $(host) + t0)); r=$(p tap); want "15 Sekunden vor Schluss noch zu früh" "$r" EARLY
sleep $((1204 - $(host) + t0)); adb shell dumpsys notification --noredact | grep -q "Entsperren unten im Bad" && say "OK   Hinweis «Bereit» kam im Stromsparen pünktlich" || say "HINWEIS «Bereit» kam im Stromsparen nicht innert 4 Sekunden"
adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; adb shell cmd statusbar expand-notifications; sleep 2; adb exec-out screencap -p > out/timer3.png; adb shell cmd statusbar collapse
r=$(p tap); want "Zweiter Tipp nach 20 echten Minuten entsperrt" "$r" FREE; want "Danach offen" "$r" "locked=false"
adb shell dumpsys battery reset; adb shell settings put global low_power 0
exit $fail
