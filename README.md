# Sleep Alarm

Wecker für Wear-OS-Uhren, der spätestens zur eingestellten Zeit klingelt und auf Wunsch etwas früher, sobald er leichten Schlaf erkennt. Eine Handy-App zeigt die Nächte und stellt den Wecker.

> **Vorabversion.** Bisher nur mit Unit-Tests und im Emulator geprüft, nicht auf einer echten Uhr. Stelle dir in den ersten Nächten einen zweiten Wecker.

**Download:** [Releases](https://github.com/TimoFiedler/Pix/releases) · Uhr ab Wear OS 3 (Android 11), Handy ab Android 10

## Installation

### Uhr
1. Einstellungen → System → Info (Pixel Watch; sonst „Info zur Uhr") → 7× auf **Build-Nummer** tippen.
2. Einstellungen → Entwickleroptionen → **ADB-Debugging** und **Debugging über WLAN** einschalten.
3. Dort **Neues Gerät koppeln** öffnen. PC und Uhr müssen im selben WLAN sein:
```
adb pair IP:KOPPLUNGSPORT        # Code von der Uhr eingeben
adb connect IP:PORT              # Port aus "Debugging über WLAN", nicht der Kopplungsport
adb -s IP:PORT install -r sleep-alarm-wear-vX.Y.Z.apk
adb -s IP:PORT shell appops set io.github.timofiedler.sleepalarm SYSTEM_ALERT_WINDOW allow
```
   Die letzte Zeile erlaubt dem Weckbildschirm, sich von selbst zu öffnen. Ab Wear OS 4 gibt es dafür keinen Schalter mehr. Ohne sie klingelt es trotzdem, ausgeschaltet wird dann über die Benachrichtigung oder in der App.

4. App öffnen, Wecker einschalten, **Benachrichtigungen erlauben**.
5. „Debugging über WLAN" danach wieder ausschalten, es kostet Akku.

### Handy (optional)
APK herunterladen und öffnen, oder per USB: `adb install -r sleep-alarm-mobile-vX.Y.Z.apk`. Beide Apps müssen aus dem Release-Bereich dieses Repos stammen, weil sie nur mit gleicher Signatur Daten austauschen. Danach die Uhr-App einmal öffnen.

Prüfsummen vergleichen: `sha256sum -c SHA256SUMS.txt`

## Bedienung

| Auf der Uhr | Wirkung |
|---|---|
| **Weckzeit** | Späteste Weckzeit. Sie gilt immer. |
| **Tage** | Ohne ausgewählten Tag klingelt der Wecker einmal. |
| **Gute Nacht** | Startet die Messung sofort. Sonst beginnt sie von selbst 90 min vor dem Weckfenster. |
| **Früh wecken** | Wie viele Minuten vorher bei leichtem Schlaf geweckt werden darf |
| **Empfindlichkeit** | Wie wenig Bewegung zum frühen Wecken reicht |
| **Puls messen** | Zusätzliches Zeichen für leichten Schlaf; braucht „Körpersensoren", am besten „Immer zulassen" |
| **Schnelltest** | Komplette Nacht in 3 Minuten: Nach 1 Minute weckt eine Bewegung, sonst klingelt es am Ende. Der echte Wecker bleibt gestellt. |

Beim Klingeln: **Schlummern** antippen (5 min), **Aus** eine Sekunde halten. Reagiert niemand, klingelt es 10 Minuten, pausiert 5 und beginnt neu, bis eine Stunde nach der Weckzeit.

## Wann er nicht klingelt
- Uhr leer oder ausgeschaltet. Geht sie binnen einer Stunde nach der Weckzeit wieder an, holt sie das Klingeln nach.
- Nach „Beenden erzwingen" in den App-Einstellungen, bis die App wieder geöffnet wird. Das gibt Android so vor.

## Technik
`core` enthält Planung und Erkennung ohne Android (Unit-Tests), `wear` die Uhr-App, `mobile` die Handy-App.

```
./gradlew :core:test testDebugUnitTest lintRelease   # Tests und Lint
./gradlew assembleRelease       # unsignierte APKs
scripts/e2e.sh <e2e.apk> deadline doze   # Gerätetests, brauchen einen Emulator
```

### Veröffentlichen
1. Version und `versionCode` in `gradle.properties` erhöhen, `docs/releases/vX.Y.Z.md` schreiben, pushen.
2. Tag `vX.Y.Z` pushen oder auf GitHub ein Release mit diesem Tag anlegen. Actions testet, signiert, hängt die APKs an und prüft sie.

Dafür müssen einmalig die Secrets `SLEEPALARM_KEYSTORE_BASE64` und `SLEEPALARM_KEYSTORE_PASSWORD` angelegt sein ([Einstellungen](https://github.com/TimoFiedler/Pix/settings/secrets/actions)). Alternativ signiert und veröffentlicht `scripts/release-local.sh` vom eigenen Rechner aus.

Weiteres: [Entscheidungen](DECISIONS.md) · [Fortschritt](PROGRESS.md) · [Feinabstimmung](docs/FEINABSTIMMUNG.md)

Kein Medizinprodukt. Alle Daten bleiben auf Uhr und Handy; die Apps haben keinen Internetzugriff.
