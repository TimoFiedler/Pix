#!/usr/bin/env bash
# Gerätetests im Wear-OS-Emulator. Aufruf: scripts/e2e.sh <apk> <test...>
# Steuert die App per Broadcast und prüft logcat (Tag SleepAlarm) sowie den Systemzustand.
set -uo pipefail
APK=$1; shift
PKG=io.github.timofiedler.sleepalarm
OUT=${OUT:-e2e-out}; mkdir -p "$OUT"
FAILED=()

# Liest die Eingabe immer ganz. "grep -q" bricht früh ab, was mit pipefail zufällige Fehlschläge ergibt
# und bei verneinten Prüfungen echte Probleme verdecken kann.
has() { grep "$@" >/dev/null; }
say() { echo "[$(date +%T)] $*"; }
cmd() { local c=$1; shift; adb shell am broadcast -n $PKG/.E2eReceiver -a e2e --include-stopped-packages --es cmd "$c" "$@" >/dev/null; }
logs() { adb logcat -d -s SleepAlarm:V 2>/dev/null; }
clear_log() { adb logcat -c; }
shot() { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }

# wait_log <regex> <sekunden>
wait_log() {
  local end=$((SECONDS + $2))
  while ((SECONDS < end)); do logs | has -E "$1" && return 0; sleep 1; done
  say "NICHT gefunden nach $2 s: $1"; return 1
}
no_log() { ! logs | has -E "$1" || { say "UNERWARTET: $1"; return 1; }; }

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

# Vibriert die Uhr gerade? Nur den Block der aktuellen Vibration auswerten, nicht den Verlauf darunter.
current_vibration() {
  adb shell dumpsys vibrator_manager | awk '
    { match($0, /^ */); ind = RLENGTH }
    !on && tolower($0) ~ /current ?vibration/ { on = 1; base = ind; print; next }
    on && ind <= base { exit }
    on { print }'
}
vibrating() { current_vibration | has "$PKG"; }
# Letzte Vibrationen mit Ergebnis (beendet, verdrängt, ignoriert ...)
vibration_history() { adb shell dumpsys vibrator_manager | grep -iE "$PKG|cancelled|superseded|ignored|status" | cut -c1-420 | tail -${1:-14}; }
ring_fg() { adb shell dumpsys activity services $PKG | grep -A40 RingService | has "isForeground=true"; }
ring_visible() { adb shell dumpsys activity activities | grep -E "ResumedActivity|topResumed" | has RingActivity; }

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
  vibrating || { say "keine Vibration laut dumpsys"; current_vibration | cut -c1-300; vibration_history; ok=1; }
  return $ok
}

reset() {
  adb shell appops set $PKG SYSTEM_ALERT_WINDOW default
  adb shell dumpsys deviceidle unforce >/dev/null 2>&1
  # Wie nachts am Arm: nicht am Ladegerät (dort legt sich der Ladebildschirm darüber)
  adb shell dumpsys battery unplug >/dev/null 2>&1
  adb shell input keyevent KEYCODE_WAKEUP
  cmd cancel-test; cmd dismiss; cmd off; sleep 2; clear_log
}

# --- Tests ---

t_deadline() { # Notfallwecker klingelt pünktlich, sichtbar, lässt sich schlummern und ausschalten
  adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow # wie in der Installationsanleitung
  cmd alarm --ei min 5; wait_log "EVALUATE cause=config .*deadline=[0-9]+" 10 || return 1
  local dl; dl=$(logs | grep -oE "cause=config .*deadline=[0-9]+" | tail -1 | grep -oE "[0-9]+$")
  adb shell dumpsys alarm | grep -A3 "Next alarm clock" | tee "$OUT/alarmclock.txt"
  adb shell input keyevent KEYCODE_HOME; sleep 1; adb shell input keyevent KEYCODE_SLEEP
  wait_log "RING_START reason=DEADLINE" 80 || return 1
  local now; now=$(adb shell date +%s%3N | tr -d '\r'); say "Verzögerung höchstens $((now - dl)) ms"
  ((now - dl < 10000)) || return 1
  sleep 3; check_ringing || return 1
  wait_visible 10 || return 1; shot ring
  wait_log "RING_SOUND" 30 || return 1
  cmd snooze; wait_log "SNOOZE cause=user" 5 || return 1; wait_log "RING_STOP" 5 || return 1
  sleep 1; ! vibrating || { say "vibriert nach Schlummern weiter"; current_vibration | cut -c1-300 | head; return 1; }
  cmd dismiss; wait_log "EVALUATE cause=dismiss phase=IDLE deadline=[0-9]+" 5
}

# Klingelt nach wenigen Sekunden vom Zifferblatt aus; $1 = Display an/aus, $2 = am Ladegerät ja/nein
screen_case() {
  adb shell dumpsys battery "$([ "$2" = ja ] && echo reset || echo unplug)" >/dev/null
  adb shell input keyevent KEYCODE_WAKEUP; adb shell input keyevent KEYCODE_HOME; sleep 2
  clear_log; cmd test --ei window 8 --ei deadline 8; adb shell input keyevent KEYCODE_HOME
  [ "$1" = an ] || adb shell input keyevent KEYCODE_SLEEP
  wait_log "RING_START reason=TEST" 20 || return 1
  local rc=1 i; for i in 1 2 3 4 5 6; do ring_visible && { rc=0; break; }; sleep 1; done
  say "Display $1, Ladegerät $2: $([ $rc = 0 ] && echo sichtbar || echo NICHT sichtbar)"
  cmd dismiss; sleep 2; return $rc
}
t_screen() { # Weckbildschirm erscheint von selbst, wenn "Über anderen Apps einblenden" erteilt ist
  local rc=0 d l
  adb shell appops set $PKG SYSTEM_ALERT_WINDOW deny; sleep 12 # Schonfrist nach der letzten eigenen Anzeige abwarten
  say "Ohne Overlay-Berechtigung (nur zur Information):"
  for d in an aus; do for l in nein ja; do screen_case $d $l || true; done; done
  adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
  say "Mit Overlay-Berechtigung:"
  for d in an aus; do for l in nein ja; do screen_case $d $l || rc=1; done; done
  [ $rc = 0 ] || screen_info
  return $rc
}

t_killed() { # Prozess tot vor dem Klingeln und während des Klingelns
  cmd alarm --ei min 5; sleep 2; cmd kill; sleep 2
  [ -z "$(adb shell pidof $PKG)" ] || { say "Prozess lebt noch"; return 1; }
  wait_log "RING_START" 80 || return 1; sleep 2; check_ringing || return 1
  say "Töte Prozess während des Klingelns"; clear_log; cmd kill
  wait_log "RING_START" 75 || return 1; sleep 2; check_ringing
}

t_doze() { # Tiefer Ruhezustand
  # Kurz vor einem setAlarmClock verlässt Android Doze immer. Deshalb: Wecker in einer Stunde, tief
  # schlafen lassen, dann die Uhrzeit bis kurz vor den Wecker vorstellen.
  adb shell settings put global auto_time 0
  adb shell input keyevent KEYCODE_HOME
  cmd alarm --ei min 3600; wait_log "cause=config .*deadline=[0-9]+" 10 || return 1
  local dl st i; dl=$(logs | grep -oE "cause=config .*deadline=[0-9]+" | tail -1 | grep -oE "[0-9]+$")
  adb shell input keyevent KEYCODE_SLEEP; sleep 2
  adb shell am set-standby-bucket $PKG restricted
  adb shell dumpsys deviceidle force-idle deep; sleep 5
  st=$(adb shell dumpsys deviceidle get deep | tr -d '\r'); say "Doze: $st"
  [ "$st" = IDLE ] || return 1
  adb shell cmd alarm set-time $((dl - 15000)); say "Uhr vorgestellt auf $(adb shell date | tr -d '\r'), Doze: $(adb shell dumpsys deviceidle get deep)"
  wait_log "RING_START reason=DEADLINE" 30; local rc=$?; sleep 2; [ $rc = 0 ] && { check_ringing || rc=1; }
  adb shell cmd alarm set-time "$(date +%s%3N)"; return $rc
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
fgs() { adb shell dumpsys activity services $PKG | grep -A40 "$1" | has "isForeground=true"; }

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

t_real_night() { # Echte Nacht statt Schnelltest: Fenster beginnt während der Messung, eine normale Bewegung weckt früh
  still; cmd alarm --ei min 180 --ei early 2; cmd night
  wait_log "TRACK_START .*test=false" 15 || return 1; wait_log "TRACK_MODE window=false" 5 || return 1
  shake # vor dem Fenster: zählt nicht
  wait_log "TRACK_MODE window=true" 150 || return 1; no_log "RING_START" || return 1
  sleep 20; shake; wait_log "SMART reason=(strong-move|single-move|moves)" 40 || return 1
  wait_log "RING_START reason=SMART" 5 || return 1; sleep 2; check_ringing || return 1; no_log "RING_START reason=DEADLINE"
}

t_track_recovers() { # Messdienst stirbt unbemerkt im Fenster: die Kontrolle startet ihn neu, Bewegung weckt früh
  still; cmd alarm --ei min 420 --ei early 30; cmd night; wait_log "TRACK_START .*test=false" 15 || return 1
  clear_log; cmd stop-tracking; wait_log "TRACK_STOP" 10 || return 1
  clear_log; wait_log "TRACK_START .*test=false" 200 || return 1
  sleep 20; shake; wait_log "RING_START reason=SMART" 45 || return 1; sleep 2; check_ringing
}

t_pulse() { # Pulsmessung im Messdienst (Schnelltest mit virtuellem Sensor)
  adb shell pm grant $PKG android.permission.BODY_SENSORS
  adb shell pm grant $PKG android.permission.BODY_SENSORS_BACKGROUND 2>/dev/null
  still; cmd pulse-on; cmd test --ei window 60 --ei deadline 70
  # Der virtuelle Sensor meldet nur Änderungen: Puls laufend zwischen 56 und 58 schwanken lassen
  (while :; do for b in 56 57 58 57; do adb emu sensor set heart-rate $b; sleep 0.7; done; done) >/dev/null 2>&1 &
  local feeder=$! rc=0
  wait_log "PULSE bpm=5[678]" 45 || { rc=1; adb emu sensor get heart-rate; adb shell dumpsys sensorservice | grep -iE -A6 "heart" | head -30; }
  kill $feeder; wait $feeder 2>/dev/null
  wait_log "RING_START reason=TEST" 60 || rc=1
  cmd pulse-off; return $rc
}

t_pulse_window() { # Echte Nacht im Weckfenster: Puls wird durchgehend gemessen, jede Minute ein Wert
  adb shell pm grant $PKG android.permission.BODY_SENSORS
  adb shell pm grant $PKG android.permission.BODY_SENSORS_BACKGROUND 2>/dev/null
  still; cmd pulse-on; cmd alarm --ei min 240 --ei early 30; cmd night
  wait_log "TRACK_START .*test=false" 15 || { cmd pulse-off; return 1; }
  (while :; do for b in 56 57 58 57; do adb emu sensor set heart-rate $b; sleep 0.7; done; done) >/dev/null 2>&1 &
  local feeder=$! rc=0 n=0 end=$((SECONDS + 200))
  while ((SECONDS < end)); do n=$(logs | grep -c "PULSE bpm=5[678]"); ((n >= 2)) && break; sleep 3; done
  ((n >= 2)) || { say "nur $n Pulswerte"; rc=1; }
  no_log "RING_START" || rc=1 # normaler Puls ohne Bewegung weckt nicht
  kill $feeder; wait $feeder 2>/dev/null; cmd pulse-off; return $rc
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

t_buzz() { # "Uhr vibrieren lassen" vom Handy: muss auch aus dem Hintergrund spürbar sein
  adb shell input keyevent KEYCODE_HOME; sleep 1; cmd buzz; sleep 1
  vibrating || { say "keine Vibration aus dem Hintergrund"; adb shell dumpsys vibrator_manager | cut -c1-200 | head -40; return 1; }
  sleep 8; ! vibrating || { say "Probe hört nicht auf"; return 1; }
}

t_vibration_steady() { # Vibration läuft beim Klingeln ohne spürbare Lücken, früh geweckt wie zur Weckzeit
  local round i miss gaps=0 bad=0
  for round in 1 2 3 4; do
    still; adb shell input keyevent KEYCODE_WAKEUP; adb shell input keyevent KEYCODE_HOME; sleep 1; clear_log
    if ((round % 2)); then cmd test --ei window 4 --ei deadline 60; wait_log "TRACK_START" 15 || return 1; sleep 6; shake
    else cmd test --ei window 6 --ei deadline 6; fi
    wait_log "RING_START" 30 || return 1; miss=0
    for i in $(seq 14); do
      sleep 0.7
      if vibrating; then miss=0; else miss=$((miss + 1)); gaps=$((gaps + 1)); say "Runde $round, Messung $i: keine Vibration"
        ((miss == 2)) && { bad=1; current_vibration | cut -c1-300; vibration_history 20; }; fi
    done
    cmd dismiss; sleep 2
  done
  say "Lücken: $gaps von 56 Messungen"; return $bad
}

t_nap() { # Nickerchen übersteht den Tod der App und lässt den echten Wecker stehen
  cmd alarm --ei min 3000; sleep 1; cmd nap --ei min 1
  wait_log "EVALUATE cause=nap-start .*deadline=[0-9]+ test=[0-9]+" 5 || return 1; cmd kill
  wait_log "RING_START reason=NAP" 80 || return 1; sleep 2; check_ringing || return 1
  clear_log; cmd dismiss; wait_log "EVALUATE cause=dismiss phase=IDLE deadline=[0-9]+ test=null" 5
}

t_skip() { # Übersprungener Wecker klingelt nicht, zurückgenommen schon
  cmd alarm --ei min 5; sleep 1; cmd skip --ei on 1; sleep 65; no_log "RING_START" || return 1
  cmd alarm --ei min 5; sleep 1; cmd skip --ei on 1; sleep 1; cmd skip --ei on 0
  wait_log "RING_START reason=DEADLINE" 75
}

t_tones() { # Jeder Weckton spielt beim Klingeln wirklich, sofort und in eingestellter Lautstärke
  local t
  for t in CLASSIC SUNRISE BELLS BIRDS KALIMBA DIGITAL WAVES FANFARE; do
    clear_log; cmd tone --es name $t --ei delay 0 --ei volume 40; cmd test --ei window 3 --ei deadline 3
    wait_log "RING_SOUND tone=$t " 15 || return 1; sleep 1; no_log "SOUND_FAILED" || return 1
    adb shell dumpsys audio | grep -E "AudioPlaybackConfiguration.*USAGE_ALARM" | has "state:started" || { say "$t: kein laufender Weckton"; adb shell dumpsys audio | grep -i "AudioPlaybackConf" | cut -c1-250 | head -5; return 1; }
    cmd dismiss; sleep 1
  done
  cmd tone --es name CLASSIC
}

t_bedtime() { # Schlafenszeit-Erinnerung erscheint, "Gute Nacht" startet die Messung und räumt sie weg
  adb shell input keyevent KEYCODE_HOME; still; cmd bedtime
  wait_log "BEDTIME_SHOWN" 140 || return 1; sleep 1
  adb shell dumpsys notification --noredact | has "channel=bedtime" || { say "Meldung fehlt"; return 1; }
  no_log "RING_START" || return 1
  cmd good-night; wait_log "TRACK_START .*test=false" 15 || return 1; sleep 1
  ! adb shell dumpsys notification --noredact | grep "NotificationRecord" | has "channel=bedtime" || { say "Meldung bleibt stehen"; return 1; }
  cmd bedtime-off
}

t_tile() { # Kachel lässt sich hinzufügen und anzeigen
  local op="am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation"
  cmd alarm --ei min 3000
  adb shell "$op add-tile --ecn component $PKG/io.github.timofiedler.sleepalarm.glance.PixTileService" | tee "$OUT/tile.txt"
  local index; index=$(grep -oE "Index=\[[0-9]+" "$OUT/tile.txt" | grep -oE "[0-9]+"); say "Kachel an Position ${index:-?}"
  adb shell "$op show-tile --ei index ${index:-0}" >/dev/null
  wait_log "TILE_SHOWN" 20 || return 1; sleep 3; shot tile
  # Geänderte Weckzeit aus dem Hintergrund: Kachel muss sich von selbst erneuern
  clear_log; cmd alarm --ei min 7200; wait_log "TILE_SHOWN" 30 || return 1; no_log "GLANCE_FAILED" || return 1
  if adb logcat -d -b crash | has "Process: $PKG"; then say "Absturz"; return 1; fi
}

ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml 2>/dev/null; }
# Mittelpunkt des Elements mit genau diesem Text
at() { ui | grep -oE "text=\"$1\"[^>]*bounds=\"[^\"]+\"" | head -1 | grep -oE '[0-9]+' | tail -4 | awk '{v[NR]=$1} END {if (NR==4) print int((v[1]+v[3])/2), int((v[2]+v[4])/2)}'; }

t_navigation() { # Untermenü öffnen und zurückwischen: landet auf der Startseite, App bleibt offen
  adb shell input keyevent KEYCODE_WAKEUP; adb shell am start -W -n $PKG/.ui.MainActivity >/dev/null; sleep 2
  local w h pos i; read -r w h < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')
  for i in $(seq 8); do
    pos=$(at Einstellungen); [ -n "$pos" ] && [ "${pos#* }" -lt $((h * 8 / 10)) ] && break
    adb shell input swipe $((w / 2)) $((h * 7 / 10)) $((w / 2)) $((h * 4 / 10)) 300; sleep 1
  done
  [ -n "$pos" ] || { say "Einstellungen nicht gefunden"; ui | grep -oE 'text="[^"]+"' | head; return 1; }
  adb shell input tap $pos; sleep 2
  [ -n "$(at Tage)" ] || { say "Einstellungen öffnen sich nicht"; return 1; }
  adb shell input swipe 5 $((h / 2)) $((w - 10)) $((h / 2)) 250; sleep 2
  adb shell dumpsys activity activities | grep -E "ResumedActivity|topResumed" | has "$PKG/.ui.MainActivity" || { say "App wurde geschlossen"; return 1; }
  # Die Animation und der UI-Abzug brauchen im Emulator unterschiedlich lange
  for i in 1 2 3 4 5; do [ -n "$(at Einstellungen)" ] && [ -z "$(at Tage)" ] && return 0; sleep 1; done
  say "nicht auf der Startseite"; ui | grep -oE 'text="[^"]+"' | head; return 1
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
