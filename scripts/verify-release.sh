#!/usr/bin/env bash
# Prüft fertige Release-Dateien: Prüfsummen, Signatur, Schlüssel, Version.
# Mit drittem Argument "compare" zusätzlich: Inhalt gleich dem hier gebauten, unsignierten APK.
set -euo pipefail
V=$1; DIR=$2; MODE=${3:-}; HERE=$(cd "$(dirname "$0")" && pwd)
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
CERT=$(cat "$HERE/release-cert.sha256")
(cd "$DIR" && sha256sum -c SHA256SUMS.txt)
for m in wear mobile; do
  [ -d "$HERE/../$m" ] || continue
  apk=$DIR/sleep-alarm-$m-v$V.apk
  "$BT/apksigner" verify --print-certs "$apk" 2>/dev/null | grep "SHA-256 digest: $CERT" >/dev/null || { echo "Falsche oder fehlende Signatur: $apk"; exit 1; }
  "$BT/aapt2" dump badging "$apk" 2>/dev/null > /tmp/badging.txt
  grep -q "versionName='$V'" /tmp/badging.txt || { echo "Falsche Version: $(head -1 /tmp/badging.txt)"; exit 1; }
  ! grep -q "application-debuggable" /tmp/badging.txt || { echo "Debug-Build!"; exit 1; }
  if [ "$MODE" = compare ]; then python3 - "$apk" "$HERE/../$m/build/outputs/apk/release/$m-release-unsigned.apk" <<'P'
import re, sys, zipfile
# Nur die Signaturdateien selbst dürfen abweichen, die Gültigkeit hat apksigner oben geprüft.
sig = re.compile(r"META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA))")
a, b = ({i.filename: i.CRC for i in zipfile.ZipFile(p).infolist() if not sig.fullmatch(i.filename)} for p in sys.argv[1:])
diff = sorted(n for n in a.keys() | b.keys() if a.get(n) != b.get(n))
if diff: sys.exit("Inhalt weicht vom Quellcode-Build ab: " + ", ".join(diff[:10]))
print(f"Inhalt stimmt mit dem Quellcode-Build überein ({len(a)} Dateien)")
P
  fi
  echo "OK: $(basename "$apk") $(grep -oE "versionCode='[0-9]+'" /tmp/badging.txt)"
done
