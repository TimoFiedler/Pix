# Feinabstimmung mit echten Schlafdaten (Phase 6)

Die Erkennung läuft mit plausiblen, aber **nicht an echten Nächten geprüften** Standardwerten. Diese Anleitung passt sie an dich an. Mindestens 5 Nächte sammeln, besser 10.

## 1. Daten sammeln
1. Abends auf der Uhr „Gute Nacht" antippen, damit die ganze Nacht gemessen wird. Sonst beginnt die Messung erst 90 Minuten vor dem Weckfenster.
2. Morgens nach dem Ausschalten auf der Uhr antippen, wie du dich fühlst (müde / okay / fit). Das landet als `mood` in den Daten.
3. Export: in der Handy-App die Nacht öffnen → „Als CSV teilen".

Dateiformat (eine Zeile je Ereignis, Zeiten in Millisekunden seit 1970):

| Zeile | Bedeutung |
|---|---|
| `N,start,fensterbeginn,weckzeit,test` | Kopfzeile der Nacht |
| `E,zeit,bewegung` | Bewegung der letzten 30 s in mg·s |
| `H,zeit,puls,schwankung` | Median und Streuung einer Pulsmessung |
| `X,zeit,ereignis` | z. B. `smart moves=2`, `ring SMART`, `dismiss user` |

**Einfachster Weg:** In der Handy-App unter „Schlaf" die Health-App verbinden. Ab drei Nächten schlägt Pix selbst die passende Empfindlichkeit vor.

## 2. Zuerst die Empfindlichkeit umstellen
Das geht ohne neuen Build und löst die meisten Fälle.

| Beobachtung | Änderung |
|---|---|
| Klingelt fast immer gleich zu Fensterbeginn | Empfindlichkeit niedriger |
| Klingelt fast nie früh, obwohl du dich bewegst | Empfindlichkeit höher |
| Früh geweckt, aber schwer wach geworden | Fenster verkleinern oder Empfindlichkeit niedriger |

## 3. Schwellen anpassen
Alle Werte stehen in `core/src/main/kotlin/…/core/LightSleepDetector.kt` in `Tuning`:

| Wert | Standard | Wirkung |
|---|---|---|
| `thresholdLow/Medium/High` | 150 / 60 / 25 mg·s | Ab wann ein 30-s-Abschnitt als bewegt zählt |
| `baselineFactor` | 3 | Hebt die Schwelle bei unruhigem Schlaf (Vielfaches des eigenen Medians) |
| `lookBackMs`, `movesNeeded` | 10 min, 2 | So viele Bewegungen in dieser Zeit lösen zu Beginn des Fensters aus |
| `singleFromLow/Medium/High` | 2/3, 1/3, 0 | Ab diesem Anteil des Fensters reicht eine Bewegung |
| `easing`, `floor` | 75 %, 8 mg·s | So weit sinkt die Schwelle bis zum Fensterende, aber nie unter `floor` |
| `strongFactor` | 5 | Ein so deutlicher Lagewechsel reicht allein |
| `hrRiseBpm`, `hrRiseShare` | 4, 8 % | Ab diesem Anstieg gegenüber der Zeit vor dem Fenster gilt der Puls als erhöht |
| `hrSustained` | 3 | So viele erhöhte Messungen in Folge wecken auch ohne Bewegung |

Vorgehen: In den CSV-Dateien ansehen, wie groß die Werte in ruhigen Stunden sind (Rauschen) und wie groß beim Umdrehen. Die mittlere Schwelle gehört deutlich über das Rauschen und unter ein typisches Umdrehen. Immer nur **einen** Wert ändern und danach mindestens drei Nächte abwarten.

`LightSleepDetector.replay` spielt gespeicherte Nächte mit geänderten Werten durch und sagt, wann geweckt worden wäre.

## 4. Absichern
```
./gradlew :core:test
```
Schlägt ein Test in `DetectionTest` wegen einer bewusst geänderten Schwelle fehl, den erwarteten Wert dort mit anpassen. Dann Version in `gradle.properties` erhöhen und neu veröffentlichen (siehe README).

**Oder:** CSV-Dateien und Notizen an Claude geben: „Passe die Erkennung mit docs/FEINABSTIMMUNG.md an diese Nächte an." Die Dateien enthalten Gesundheitsdaten, also nicht in dieses öffentliche Repo legen.

## Grenzen
Bewegung und Puls am Handgelenk schätzen den Schlaf nur grob. Das ist kein Schlaflabor und kein Medizinprodukt. Die späteste Weckzeit gilt immer, egal was die Erkennung meint.
