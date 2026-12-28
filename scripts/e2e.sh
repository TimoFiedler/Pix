#!/usr/bin/env bash
# Gerätetests im Wear-OS-Emulator. Aufruf: scripts/e2e.sh <apk> <test...>
# Steuert die App per Broadcast und prüft logcat (Tag SleepAlarm) sowie den Systemzustand.
set -uo pipefail
APK=$1; shift
PKG=io.github.timofiedler.sleepalarm
OUT=${OUT:-e2e-out}; mkdir -p "$OUT"
FAILED=()

say() { echo "[$(date +%T)] $*"; }
cmd() { local c=$1; shift; adb shell am broadcast -n $PKG/.E2eReceiver -a e2e --include-stopped-packages --es cmd "$c" "$@" >/dev/null; }
logs() { adb logcat -d -s SleepAlarm:V 2>/dev/null; }
clear_log() { adb logcat -c; }
shot() { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }

# wait_log <regex> <sekunden>
wait_log() {
  local end=$((SECONDS + $2))
  while ((SECONDS < end)); do logs | grep -qE "$1" && return 0; sleep 1; done
  say "NICHT gefunden nach $2 s: $1"; return 1
}
no_log() { ! logs | grep -qE "$1" || { say "UNERWARTET: $1"; return 1; }; }

boot_id() { timeout 5 adb shell cat /proc/sys/kernel/random/boot_id 2>/dev/null | tr -d '\r'; }
# Startet neu und wartet, bis wirklich ein neuer Bootvorgang fertig ist.
reboot_device() {
  local old id end; old=$(boot_id); adb reboot; end=$((SECONDS + 120))
  while ((SECONDS < end)); do sleep 2; id=$(boot_id); [ -n "$id" ] && [ "$id" != "$old" ] && { wait_boot; return; }; done
  say "Neustart nicht erkannt"; return 1
}
wait_boot() {
  adb wait-for-device
  local end=$((SECONDS + 240))
  while ((SECONDS < end)); do
    [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && { sleep 3; return 0; }
    sleep 2
  done
  say "Boot-Zeitüberschreitung"; return 1
}

# Vibriert die Uhr wirklich? Das System führt darüber Buch.
vibrating() { adb shell dumpsys vibrator_manager | grep -A25 -iE "current ?vibration" | grep -q "$PKG"; }
ring_fg() { adb shell dumpsys activity services $PKG | grep -A40 RingService | grep -q "isForeground=true"; }
ring_visible() { adb shell dumpsys activity activities | grep -E "ResumedActivity|topResumed" | grep -q RingActivity; }

# Weckbildschirm muss von selbst erscheinen
wait_visible() {
  for i in $(seq "$1"); do ring_visible && { say "Weckbildschirm sichtbar nach $i s"; return 0; }; sleep 1; done
  say "Weckbildschirm nicht sichtbar"; screen_info; return 1
}
screen_info() {
  adb shell dumpsys activity activities | grep -E "ResumedActivity|topResumed|RingActivity|mSleeping" | head -12
  adb shell dumpsys power | grep -E "mWakefulness=|mHoldingDisplay" | head
  adb shell dumpsys notification --noredact | grep -A30 "pkg=$PKG" | grep -E "NotificationRecord|fullscreen|importance=|flags=" | head
  adb shell cmd appops get $PKG USE_FULL_SCREEN_INTENT
  adb logcat -d | grep -iE "background activity|BAL_|fullscreen|full.screen|RingActivity" | tail -25
}

check_ringing() {
  local ok=0
  ring_fg || { say "RingService nicht im Vordergrund"; ok=1; }
  vibrating || { say "keine Vibration laut dumpsys"; ok=1; }
  return $ok
}

reset() {
  adb shell dumpsys deviceidle unforce >/dev/null 2>&1
  # Wie nachts am Arm: nicht am Ladegerät (dort legt sich der Ladebildschirm darüber)
  adb shell dumpsys battery unplug >/dev/null 2>&1
  adb shell input keyevent KEYCODE_WAKEUP
  cmd cancel-test; cmd dismiss; cmd off; sleep 2; clear_log
}

# --- Tests ---

t_deadline() { # Notfallwecker klingelt pünktlich, sichtbar, lässt sich schlummern und ausschalten
  cmd alarm --ei min 5; wait_log "EVALUATE cause=config .*deadline=[0-9]+" 10 || return 1
  local dl; dl=$(logs | grep -oE "cause=config .*deadline=[0-9]+" | tail -1 | grep -oE "[0-9]+$")
  adb shell dumpsys alarm | grep -A3 "Next alarm clock" | tee "$OUT/alarmclock.txt"
  adb shell input keyevent KEYCODE_SLEEP
  wait_log "RING_START reason=DEADLINE" 80 || return 1
  local now; now=$(adb shell date +%s%3N | tr -d '\r'); say "Verzögerung höchstens $((now - dl)) ms"
  ((now - dl < 10000)) || return 1
  sleep 3; check_ringing || return 1
  wait_visible 10 || return 1; shot ring
  wait_log "RING_SOUND" 30 || return 1
  cmd snooze; wait_log "SNOOZE cause=user" 5 || return 1; wait_log "RING_STOP" 5 || return 1
  sleep 1; ! vibrating || { say "vibriert nach Schlummern weiter"; return 1; }
  cmd dismiss; wait_log "EVALUATE cause=dismiss phase=IDLE deadline=[0-9]+" 5
}

t_charging() { # Weckbildschirm auch am Ladegerät und bei eingeschaltetem Display
  adb shell dumpsys battery reset; cmd alarm --ei min 5
  adb shell input keyevent KEYCODE_SLEEP
  wait_log "RING_START reason=DEADLINE" 80 || return 1; wait_visible 10 || return 1
  cmd dismiss; sleep 2; adb shell dumpsys battery unplug; adb shell input keyevent KEYCODE_WAKEUP; adb shell input keyevent KEYCODE_HOME
  clear_log; cmd alarm --ei min 5; wait_log "RING_START reason=DEADLINE" 80 || return 1; wait_visible 10
}

t_killed() { # Prozess tot vor dem Klingeln und während des Klingelns
  cmd alarm --ei min 5; sleep 2; cmd kill; sleep 2
  [ -z "$(adb shell pidof $PKG)" ] || { say "Prozess lebt noch"; return 1; }
  wait_log "RING_START" 80 || return 1; sleep 2; check_ringing || return 1
  say "Töte Prozess während des Klingelns"; clear_log; cmd kill
  wait_log "RING_START" 75 || return 1; sleep 2; check_ringing
}

t_doze() { # Tiefer Ruhezustand
  cmd alarm --ei min 15; sleep 2
  adb shell dumpsys battery unplug; adb shell input keyevent KEYCODE_SLEEP; sleep 2
  adb shell dumpsys deviceidle force-idle deep
  # Android verlässt Doze normalerweise schon 30 min vor einem setAlarmClock. Schonfrist für den Test aufheben.
  adb shell device_config put device_idle min_time_to_alarm 1000
  adb shell settings put global device_idle_constants min_time_to_alarm=1000
  adb shell dumpsys deviceidle force-idle deep
  # Der Emulator springt gern kurz in ein Wartungsfenster; weiterschalten, bis er wirklich schläft.
  local st i; for i in 1 2 3 4 5 6; do
    st=$(adb shell dumpsys deviceidle get deep | tr -d '\r'); say "Doze: $st"
    [ "$st" = IDLE ] && break; adb shell dumpsys deviceidle step deep; sleep 1
  done
  [ "$st" = IDLE ] || return 1
  wait_log "RING_START reason=DEADLINE" 90 || return 1; sleep 2; check_ringing
}

t_reboot() { # Neustart vor der Weckzeit
  cmd alarm --ei min 120; sleep 2; clear_log; reboot_device || return 1
  wait_log "EVALUATE .*deadline=[0-9]+" 60 || return 1
  no_log "RING_START" || return 1
  wait_log "RING_START reason=DEADLINE" 180 || return 1; sleep 2; check_ringing
}

t_missed() { # Weckzeit liegt während des Neustarts: wird nachgeholt
  cmd alarm --ei min 0; sleep 1
  local dl now; dl=$(logs | grep -oE "deadline=[0-9]+" | tail -1 | grep -oE "[0-9]+")
  now=$(adb shell date +%s%3N | tr -d '\r'); local left=$(((dl - now) / 1000)); say "noch $left s"
  ((left > 6)) && sleep $((left - 5))
  reboot_device || return 1
  wait_log "RING_START reason=(MISSED|DEADLINE)" 60 || return 1; sleep 2; check_ringing
}

t_locked_reboot() { # Neustart mit PIN-Sperre: klingelt vor der ersten Entsperrung
  adb shell locksettings set-pin 1234 || return 1
  cmd alarm --ei min 120; sleep 2; reboot_device || return 1
  local st; st=$(adb shell dumpsys user | grep -m1 -oE "RUNNING_(LOCKED|UNLOCKED)"); say "Nutzer: $st"
  local rc=0
  [ "$st" = RUNNING_LOCKED ] || { say "nicht gesperrt, Test nicht aussagekräftig"; rc=1; }
  if wait_log "RING_START" 180; then sleep 2; check_ringing || rc=1; else rc=1; fi
  shot ring_locked
  adb shell locksettings clear --old 1234; adb shell input keyevent KEYCODE_WAKEUP
  return $rc
}

t_quicktest() { # Schnelltest ohne Bewegung: klingelt an der Deadline, echter Wecker bleibt gestellt
  cmd alarm --ei min 3000; sleep 1; cmd test --ei window 10 --ei deadline 40
  wait_log "EVALUATE cause=test-start .*deadline=[0-9]+ test=[0-9]+" 5 || return 1
  wait_log "RING_START reason=TEST" 50 || return 1; sleep 2; check_ringing || return 1
  cmd dismiss; wait_log "EVALUATE cause=dismiss phase=IDLE deadline=[0-9]+ test=null" 5
}

# Bewegung über die virtuellen Sensoren: ruhig liegen bzw. Handgelenk drehen
still() { adb emu sensor set acceleration 0:0:9.81 >/dev/null; }
shake() { for v in 9:2:1 0:9:3 -9:0:2 1:-9:4 9:2:1; do adb emu sensor set acceleration $v >/dev/null; sleep 0.7; done; still; }
fgs() { adb shell dumpsys activity services $PKG | grep -A40 "$1" | grep -q "isForeground=true"; }

t_motion() { # Schnelltest mit Bewegung: vor dem Fenster ignoriert, im Fenster früh geweckt
  still; cmd test --ei window 25 --ei deadline 120
  wait_log "TRACK_START .*test=true" 10 || return 1; fgs TrackingService || { say "Messdienst nicht im Vordergrund"; return 1; }
  wait_log "EPOCH" 15 || return 1; shake
  sleep 4; no_log "RING_START" || return 1
  sleep 18; shake
  wait_log "SMART reason=test-move" 15 || return 1; wait_log "RING_START reason=SMART" 5 || return 1
  sleep 2; check_ringing || return 1
  no_log "RING_START reason=TEST" || return 1
  cmd dismiss; wait_log "TRACK_STOP" 5 && wait_log "EVALUATE cause=dismiss phase=IDLE deadline=null test=null" 5
}

t_pulse() { # Pulsmessung im Messdienst (Schnelltest mit virtuellem Sensor)
  adb shell pm grant $PKG android.permission.BODY_SENSORS
  adb shell pm grant $PKG android.permission.BODY_SENSORS_BACKGROUND 2>/dev/null
  still; adb emu sensor set heart-rate 57; cmd pulse-on; cmd test --ei window 60 --ei deadline 70
  wait_log "PULSE bpm=57" 45 || { adb emu sensor status | tail -30; return 1; }
  wait_log "RING_START reason=TEST" 60; local rc=$?; cmd pulse-off; return $rc
}

t_smart_then_killed() { # Früh geweckt, nicht reagiert, Prozess stirbt: es muss weiterklingeln
  still; cmd test --ei window 5 --ei deadline 60
  wait_log "TRACK_START" 10 || return 1; sleep 8; shake
  wait_log "RING_START reason=SMART" 15 || return 1; clear_log; cmd kill
  wait_log "RING_START" 75 || return 1; sleep 2; check_ringing
}

t_night_killed() { # Gemessene Nacht: Messdienst stirbt und kommt wieder, Wecker klingelt trotzdem
  still; cmd alarm --ei min 60 --ei early 30; cmd night; wait_log "TRACK_START .*test=false" 10 || return 1
  clear_log; cmd kill
  wait_log "RING_START reason=(DEADLINE|SMART)" 130 || return 1; sleep 2; check_ringing
}

adb install -r -g "$APK" >/dev/null || { echo "Installation fehlgeschlagen"; exit 1; }
adb shell am start -W -n $PKG/.ui.MainActivity | grep -E "Status|TotalTime"; sleep 4; shot main
pid=$(adb shell pidof $PKG); [ -n "$pid" ] || { echo "App startet nicht"; adb logcat -d -b crash | tail -40; exit 1; }

for t in "$@"; do
  echo "::group::$t"; reset; start=$SECONDS
  if "t_$t"; then r=BESTANDEN; else r=FEHLER; FAILED+=("$t"); adb logcat -d -b crash | grep -A25 "Process: $PKG"; logs | tail -40; fi
  logs > "$OUT/$t.log"
  echo "::endgroup::"; echo "$r $t ($((SECONDS - start)) s)" | tee -a "$OUT/ergebnis.txt"
done
[ ${#FAILED[@]} = 0 ] || { echo "Fehlgeschlagen: ${FAILED[*]}"; exit 1; }
