#!/usr/bin/env bash
# Starttest der Handy-App: optimierter Release-Build, mit Wegwerfschlüssel signiert. Aufruf: smoke-mobile.sh <apk>
set -euo pipefail
PKG=io.github.timofiedler.sleepalarm; T=$(mktemp -d)
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
keytool -genkeypair -keystore "$T/k.p12" -storetype PKCS12 -storepass android -alias a -keyalg RSA -dname CN=Test >/dev/null 2>&1
"$BT/apksigner" sign --ks "$T/k.p12" --ks-pass pass:android --out "$T/app.apk" "$1"
adb install -r "$T/app.apk"
adb logcat -c

# Bildschirminhalt als Text holen und auf eine Beschriftung warten
screen() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml 2>/dev/null; }
expect() {
  for i in $(seq 15); do screen > "$T/ui.xml" || true; grep -q "$1" "$T/ui.xml" && { echo "OK: $1"; return 0; }; sleep 1; done
  echo "FEHLT: $1"; grep -oE 'text="[^"]+"' "$T/ui.xml" | head -40; adb logcat -d -b crash | tail -40; return 1
}
# Auf eine Beschriftung tippen
tap() {
  local b; b=$(grep -oE "text=\"$1\"[^>]*bounds=\"[^\"]+\"" "$T/ui.xml" | head -1 | grep -oE '[0-9]+' | tail -4 | tr '\n' ' ')
  set -- $b; adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
}

adb shell am start -W -n $PKG/.mobile.MainActivity
expect "Noch keine Verbindung zur Uhr"; expect "Früh wecken"
tap 45; expect "bis 45 min vorher"
tap 06:30; expect "Speichern"; tap Speichern; expect "spätestens"
tap Schlaf; expect "Noch keine Nacht"
# Echter Health-Connect-Dialog: Pix muss dort um Schlafdaten bitten dürfen
expect Verbinden; tap Verbinden; expect "healthconnect"; adb shell input keyevent KEYCODE_BACK; expect "Schlaf"
tap Uhr; expect "Uhr vibrieren lassen"; tap "Uhr vibrieren lassen"
size=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); w=${size%x*}; h=${size#*x}
# Scrollt, bis die Beschriftung oberhalb der Navigationsleiste steht, und tippt sie an
scroll_tap() {
  local y
  for i in $(seq 12); do
    screen > "$T/ui.xml" || true
    y=$(grep -oE "text=\"$1\"[^>]*bounds=\"[^\"]+\"" "$T/ui.xml" | head -1 | grep -oE '[0-9]+' | tail -1 || true) # nicht im Bild ist kein Fehler
    if [ -n "$y" ] && [ "$y" -lt $((h * 85 / 100)) ]; then echo "OK: $1"; tap "$1"; sleep 1; return 0; fi
    adb shell input swipe $((w / 2)) $((h * 65 / 100)) $((w / 2)) $((h * 45 / 100)) 600; sleep 1
  done
  echo "FEHLT beim Scrollen: $1"; grep -oE 'text="[^"]+"' "$T/ui.xml" | head -40; return 1
}
scroll_tap Vibration; scroll_tap Herzschlag; scroll_tap Weckton; scroll_tap Kalimba
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.mobile.MainActivity; expect "Noch keine Verbindung"
if adb logcat -d -b crash | grep "Process: $PKG" >/dev/null; then adb logcat -d -b crash | tail -40; exit 1; fi
echo "BESTANDEN Handy-Starttest"
