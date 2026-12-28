#!/usr/bin/env bash
# Ersatzweg, solange die Signier-Secrets in GitHub fehlen: baut, signiert, taggt und veröffentlicht
# den aktuellen Commit. Den Tag-Lauf danach bei Bedarf wiederholen: Er prüft die Dateien unabhängig nach.
# Voraussetzung: angemeldetes gh mit Schreibrecht (in Claude-Cloud-Sitzungen gesperrt).
set -euo pipefail
cd "$(dirname "$0")/.."
V=$(grep -oP '(?<=^app.versionName=).*' gradle.properties); TAG=v$V
REPO=${REPO:-TimoFiedler/Pix}; NOTES=docs/releases/$TAG.md; OUT=build/release
[ -z "$(git status --porcelain)" ] || { echo "Erst alles committen"; exit 1; }
[ -f "$NOTES" ] || { echo "$NOTES fehlt"; exit 1; }
T=$(for m in wear mobile; do [ -d $m ] && echo ":$m:assembleRelease"; done)
./gradlew $T
scripts/sign.sh "$V" "$OUT"
git tag -a "$TAG" -m "Sleep Alarm $TAG"
git push origin "$TAG"
ID=$(jq -n --arg t "$TAG" --rawfile b "$NOTES" '{tag_name:$t,name:("Sleep Alarm "+$t),body:$b,prerelease:true,draft:false}' \
  | gh api "repos/$REPO/releases" --input - --jq .id)
for f in "$OUT"/*.apk "$OUT"/SHA256SUMS.txt; do
  gh api -X POST "https://uploads.github.com/repos/$REPO/releases/$ID/assets?name=$(basename "$f")" \
    -H "Content-Type: application/octet-stream" --input "$f" --jq '[.name,.size,.state]|@tsv'
done
