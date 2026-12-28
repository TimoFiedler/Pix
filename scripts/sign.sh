#!/usr/bin/env bash
# Signiert die Release-APKs und prüft sie. Aufruf: scripts/sign.sh <version> <zielordner>
# Umgebung: SLEEPALARM_KEYSTORE (Pfad), SLEEPALARM_KEYSTORE_PASSWORD, ANDROID_HOME
set -euo pipefail
V=$1; OUT=$2; HERE=$(cd "$(dirname "$0")" && pwd)
: "${SLEEPALARM_KEYSTORE:?}" "${SLEEPALARM_KEYSTORE_PASSWORD:?}"
export SLEEPALARM_KEYSTORE_PASSWORD
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
mkdir -p "$OUT"; rm -f "$OUT"/*.apk "$OUT"/SHA256SUMS.txt
for m in wear mobile; do
  in=$HERE/../$m/build/outputs/apk/release/$m-release-unsigned.apk
  [ -f "$in" ] || { [ -d "$HERE/../$m" ] && { echo "$in fehlt"; exit 1; } || continue; }
  "$BT/apksigner" sign --ks "$SLEEPALARM_KEYSTORE" --ks-type PKCS12 --ks-key-alias sleepalarm \
    --ks-pass env:SLEEPALARM_KEYSTORE_PASSWORD --out "$OUT/sleep-alarm-$m-v$V.apk" "$in"
  rm -f "$OUT"/*.idsig
done
(cd "$OUT" && sha256sum *.apk > SHA256SUMS.txt)
"$HERE/verify-release.sh" "$V" "$OUT"
