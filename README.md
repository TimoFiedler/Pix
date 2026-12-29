# Pix

Wecker für Wear-OS-Uhren im Pixel-Stil. Er klingelt spätestens zur eingestellten Zeit und auf Wunsch etwas früher, sobald er leichten Schlaf erkennt. Die Handy-App zeigt deine Nächte und stellt den Wecker.

![Pix auf der Uhr: Startseite, Weckbildschirm, Nickerchen, Wecktöne, Morgenansicht](docs/bilder/uhr.png)

![Pix auf dem Handy: Wecker, Schlafübersicht, Vibrationsmuster, Schlafphasen](docs/bilder/handy.png)

<sub>Bilder aus den Tests mit erfundenen Beispieldaten.</sub>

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

**Auf der Uhr**

| | |
|---|---|
| **Große Uhrzeit** | Späteste Weckzeit, antippen zum Stellen. Sie gilt immer. |
| **Gute Nacht** | Startet die Messung sofort. Sonst beginnt sie von selbst 90 min vor dem Weckfenster. |
| **Letzte Nacht** | Verlauf, ruhige Zeit, Bewegungen, Puls |
| **Überspringen** | Lässt nur den nächsten Wecker ausfallen, „Doch wecken" nimmt es zurück |
| **Nickerchen** | Weckt nach 10 bis 90 min, der echte Wecker bleibt gestellt |
| **Einstellungen** | Tage, früh wecken, Empfindlichkeit, Vibrationsmuster und Weckton (spielen beim Antippen eine Probe), Toneinsatz, Lautstärke, Schlummern, Schlafziel, Schlafenszeit-Erinnerung, Puls, Schnelltest |
| **Kachel und Komplikation** | Nächster Wecker und „Gute Nacht" neben dem Zifferblatt bzw. darauf. Lange aufs Zifferblatt oder die Kacheln drücken, dann „Pix" hinzufügen. |

**Schnelltest:** eine Nacht in 3 Minuten. Nach 1 Minute weckt eine Bewegung, sonst klingelt es am Ende. Der echte Wecker bleibt gestellt.

**Auf dem Handy:** *Wecker* stellt Weckzeit, eigene Zeiten je Tag und den Reservewecker und zeigt, ob die Uhr es bestätigt hat. *Schlaf* zeigt letzte Nacht, Woche, Durchschnitte und was auffällt. *Uhr* zeigt, ob alles eingerichtet ist, regelt Vibration und Ton und sichert deine Daten. Dazu gibt es ein Widget für den Startbildschirm.

**Schlafphasen:** Pix kann die Phasen deiner Health-App (z. B. Google Health) über Health Connect lesen, neben der eigenen Messung zeigen und daraus die passende Empfindlichkeit vorschlagen: *Schlaf* → „Verbinden". Fürs Wecken selbst zählen Bewegung und Puls, denn die Phasen entstehen erst am Morgen.

„Ruhig" heißt: keine nennenswerte Bewegung. Eigene Schlafphasen berechnet Pix nicht.

Beim Klingeln: den linken Knopf antippen zum Schlummern, **Halten** gedrückt halten zum Ausschalten, bis sich der Ring schließt. Danach fragt Pix, wie du dich fühlst; das hilft später beim Abstimmen. Reagiert niemand, klingelt es 10 Minuten, pausiert für die Schlummerzeit und beginnt neu, bis eine Stunde nach der Weckzeit.

## Wann er nicht klingelt
- Uhr leer oder ausgeschaltet. Geht sie binnen einer Stunde nach der Weckzeit wieder an, holt sie das Klingeln nach.
- Nach „Beenden erzwingen" in den App-Einstellungen, bis die App wieder geöffnet wird. Das gibt Android so vor.

## Technik
`core` enthält Planung und Erkennung ohne Android (Unit-Tests), `wear` die Uhr-App, `mobile` die Handy-App, `shared` Schrift, Symbole, Wecktöne und Formen für beide. Die Wecktöne sind selbst erzeugt.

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

Schrift: [Google Sans Flex](docs/lizenzen/GoogleSansFlex-OFL.txt) (OFL 1.1). Symbole: [Material Symbols](https://fonts.google.com/icons) (Apache 2.0).

Kein Medizinprodukt. Alle Daten bleiben auf Uhr und Handy; die Apps haben keinen Internetzugriff.
