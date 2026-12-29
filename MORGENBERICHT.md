# Morgenbericht

> Vom ersten Tag (v0.1.0). Aktuell ist v0.2.1 „Pix", siehe [Notizen](docs/releases/v0.2.1.md). Die Schritte 1 bis 3 gelten weiter, Links und Dateinamen sind auf v0.2.1 angepasst.

**Release:** noch nicht online. Tags, Releases und Secrets sind für diese Cloud-Sitzung gesperrt, dafür brauche ich dich (Schritte 1 bis 3, etwa 5 Minuten). Die fertig signierten APKs liegen im Chat, du kannst sie sofort installieren.

## Was funktioniert
Geprüft mit Unit-Tests und in Emulatoren auf GitHub Actions (Wear OS mit Android 14 und 16), alle grün:
- Notfallwecker klingelt pünktlich (gemessen unter 3 s), auch bei beendetem Prozess, aus Doze heraus, nach Neustart und vor der PIN-Eingabe. Während des Neustarts Verpasstes wird nachgeholt.
- Schnelltest, frühes Wecken durch Bewegung, Pulsmessung mit virtuellem Sensor
- Stirbt die App beim Klingeln oder Messen, klingelt es trotzdem weiter bzw. pünktlich.
- Handy-App startet und lässt sich bedienen.

## Was nicht funktioniert oder ungetestet ist
- **Nichts lief bisher auf echter Uhr oder echtem Handy.** Stelle in den ersten Nächten einen zweiten Wecker.
- **Ohne den `appops`-Befehl unten öffnet sich der Weckbildschirm nicht von selbst.** Klingeln funktioniert trotzdem.
- Ungetestet: Abgleich Uhr und Handy, Akkuverbrauch, Güte der Schlaferkennung (Schwellen geschätzt), Schlafenszeit- und Kinomodus, Release-Workflow.
- Doze wurde mit vorgestellter Uhrzeit geprüft, nicht mit einer echten Nacht.
- Die „früheren Anweisungen" mit den Phasen lagen mir nicht vor. Bitte DECISIONS.md abgleichen.

## Deine nächsten Schritte
**1. Schlüssel sichern, möglichst sofort.** Er liegt nur in dieser Cloud-Sitzung und verschwindet mit ihr. Ohne ihn musst du die Apps bei einem Update neu installieren. Ordner: `/tmp/claude-0/s/244356828018/scratchpad/sleep-alarm-keystore/` (Kopie von `/home/user/sleep-alarm-keystore/`), Dateien `sleep-alarm-release.p12` und `keystore-passwort.txt`.

**2. Secrets anlegen** (PowerShell mit [GitHub CLI](https://cli.github.com), im Ordner mit beiden Dateien):
```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\sleep-alarm-release.p12")) | gh secret set SLEEPALARM_KEYSTORE_BASE64 -R TimoFiedler/Pix
(Get-Content keystore-passwort.txt -Raw).Trim() | gh secret set SLEEPALARM_KEYSTORE_PASSWORD -R TimoFiedler/Pix
```
**3. Veröffentlichen:** [vorausgefülltes Release öffnen](https://github.com/TimoFiedler/Pix/releases/new?tag=v0.2.1&target=claude%2Fpensive-mccarthy-ml41qy&title=Pix%20v0.2.1&prerelease=1) und „Publish release" klicken. Actions testet, signiert und hängt die APKs an ([Status](https://github.com/TimoFiedler/Pix/actions)).

**4. Installieren** (Uhr: Entwickleroptionen → „Debugging über WLAN" → „Neues Gerät koppeln"):
```
adb pair IP:KOPPLUNGSPORT
adb connect IP:PORT
adb -s IP:PORT install -r sleep-alarm-wear-v0.2.1.apk
adb -s IP:PORT shell appops set io.github.timofiedler.sleepalarm SYSTEM_ALERT_WINDOW allow
adb -d install -r sleep-alarm-mobile-v0.2.1.apk
```
**5. Schnelltest** auf der Uhr: einmal still liegen lassen (klingelt nach 3 min), einmal nach 1 min bewegen (klingelt früher).

**6. Nach 5 bis 10 Nächten:** [Feinabstimmung](docs/FEINABSTIMMUNG.md)
