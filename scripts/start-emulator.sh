#!/usr/bin/env bash
# Startet einen Emulator auf dem GitHub-Runner. Aufruf: start-emulator.sh <system-image> [geräteprofil]
set -euo pipefail
IMAGE=$1; DEVICE=${2:-wearos_large_round}; OUT=${OUT:-e2e-out}; mkdir -p "$OUT"
SDK=$ANDROID_HOME/cmdline-tools/latest/bin; ADB=$ANDROID_HOME/platform-tools/adb
# avdmanager und emulator suchen AVDs sonst an verschiedenen Orten
export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p "$ANDROID_AVD_HOME"
# Downloads von Google brechen gelegentlich ab
for try in 1 2 3; do
  "$SDK/sdkmanager" "$IMAGE" emulator platform-tools > "$OUT/sdk.log" 2>&1 && break
  echo "SDK-Download fehlgeschlagen, Versuch $try"; tail -3 "$OUT/sdk.log" | cut -c1-200
  [ $try = 3 ] && exit 1; sleep 10
done
echo no | "$SDK/avdmanager" create avd -f -n wear -k "$IMAGE" -d "$DEVICE"
"$ANDROID_HOME/emulator/emulator" -accel-check || true
nohup "$ANDROID_HOME/emulator/emulator" -avd wear -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics \
  -gpu swiftshader_indirect > "$OUT/emulator.log" 2>&1 &
PID=$!
for i in $(seq 150); do
  kill -0 $PID 2>/dev/null || { echo "Emulator beendet sich:"; tail -40 "$OUT/emulator.log"; exit 1; }
  if [ "$(timeout 5 "$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then
    echo "Gebootet nach $((i * 2)) s oder mehr"; sleep 5; exit 0
  fi
  sleep 2
done
echo "Emulator bootet nicht:"; tail -40 "$OUT/emulator.log"; "$ADB" devices; exit 1
