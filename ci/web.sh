# Web-Apps während der echten Sperre, mit echtem Chrome. Wird von e2e.sh eingebunden.
. ci/chrome.sh
top(){ adb shell dumpsys activity activities | grep -m1 ResumedActivity; }
is(){ top | grep -q "$1"; }
adb shell setprop log.tag.Riegel DEBUG
spur(){ adb logcat -d -s Riegel:D | tail -14; adb shell dumpsys usagestats | grep ACTIVITY_RESUMED | tail -5 | cut -c1-150; }
waits(){ for i in $(seq 15); do is "$1" && return 0; sleep 1; done; top; return 1; }
# Farbe der Seite: blau = Web-App, rot = draussen, grün = eigene Adresse
farbe(){ adb exec-out screencap | python3 -c "
import sys,struct
d=sys.stdin.buffer.read(); w,h=struct.unpack('<II',d[:8]); o=len(d)-w*h*4+(420*w+900)*4
r,g,b=d[o:o+3]; print('rot' if r>200 and g<80 and b<80 else 'blau' if b>200 and r<80 and g<80 else 'gruen' if g>200 and r<80 else 'andere %d %d %d'%(r,g,b))"; }
bild(){ adb exec-out screencap -p > out/web_$1.png; }
ist(){ f=$(farbe); [ "$f" = "$1" ] || { echo "Farbe $f statt $1"; top; return 1; }; }
heim(){ adb shell input keyevent HOME; sleep 2; }
frei(){ webapp 1; sleep 14; bild 1; is SameTaskWebApkActivity && ist blau; }
zu(){ heim; webapp 2; waits BlockedActivity; }
chrome(){ heim; adb shell monkey -p com.android.chrome -c android.intent.category.LAUNCHER 1 >/dev/null; waits BlockedActivity; }
adresse(){ heim; adb shell am start -a android.intent.action.VIEW -d http://127.0.0.1:8000/draussen.html com.android.chrome >/dev/null; waits BlockedActivity; }
verlauf(){ heim; adb shell input keyevent APP_SWITCH; sleep 3; adb shell input tap 540 1100; sleep 6; bild verlauf_$1; is "$1"; }
link(){ heim; webapp 1; sleep 8; adb shell input tap 700 $1; sleep 2; bild link_$1; sleep 7; bild link_danach_$1; if is BlockedActivity; then echo "gesperrt statt zurück"; return 0; fi; is SameTaskWebApkActivity && ist blau; }
eigen(){ heim; webapp 1; sleep 8; adb shell input tap 700 1700; sleep 9; bild eigen; is SameTaskWebApkActivity && ist gruen; }
alle(){
  check "$1: freigegebene Web-App bleibt offen" frei
  check "$1: andere Web-App ist gesperrt" zu
  check "$1: normales Chrome ist gesperrt" chrome
  check "$1: Adresse in Chrome ist gesperrt" adresse
  check "$1: Web-App nach der Sperre wieder offen, 3 Mal" nach
  check "$1: aus der Web-App ins normale Chrome ist gesperrt, 3 Mal" aus
  check "$1: Link im gleichen Fenster führt nicht hinaus" link 850
  check "$1: Link in neuem Fenster führt nicht hinaus" link 1280
  check "$1: Seite auf der eigenen Adresse bleibt offen" eigen
  heim; webapp 1; sleep 8
  check "$1: über die App-Übersicht unklar, darum gesperrt" verlauf BlockedActivity
}
nach(){ for k in 1 2 3; do adresse || return 1; sleep 2; frei || { spur; return 1; }; done; }
aus(){ aus3 || { spur; return 1; }; }
aus3(){ for k in 1 2 3; do heim; webapp 1; sleep 7; is SameTaskWebApkActivity || return 1; adb shell am start -a android.intent.action.VIEW -d http://127.0.0.1:8000/draussen.html com.android.chrome >/dev/null; waits BlockedActivity || return 1; sleep 3; is BlockedActivity || return 1; done; }
adb shell appops set app.riegel GET_USAGE_STATS allow; sleep 2
alle "Mit Nutzungszugriff"
adb shell appops set app.riegel GET_USAGE_STATS ignore; sleep 2
alle "Ohne Nutzungszugriff"
adb shell appops set app.riegel GET_USAGE_STATS allow
adb uninstall org.chromium.webapk.probe2; webapp 1; sleep 8
check "Über die App-Übersicht: nur eine Web-App, offen" verlauf SameTaskWebApkActivity
adb shell run-as app.riegel cat shared_prefs/riegel3.xml | grep -o 'name="windows">.*' | sed 's/&quot;/"/g' | tr ',' '\n' > out/fenster.txt
