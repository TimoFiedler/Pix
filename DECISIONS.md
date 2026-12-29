# Entscheidungen

| Thema | Entscheidung | Grund |
|---|---|---|
| **Ausgangslage** | Funktionsumfang aus dem Nachtauftrag abgeleitet | Die „früheren Anweisungen" mit den Phasen 1 bis 6 lagen dieser Sitzung nicht vor. Bitte abgleichen. |
| Branch | `claude/pensive-mccarthy-ml41qy`, Projekt im Wurzelordner | Repo war leer. Die Cloud-Umgebung erlaubt nur diesen Branch. Er wurde dadurch Standard-Branch; ein PR ist mangels Ziel-Branch nicht möglich. |
| Verlässlichkeit | Weckzeit liegt immer als `setAlarmClock` beim System, unabhängig von Messung und Handy | Übersteht Doze und Prozessende. Fällt die Messung aus, fehlt nur das frühe Wecken. |
| Kontrollwecker | Zweiter Systemwecker 60 s nach jedem Klingelzeitpunkt | Fängt Abstürze beim oder während des Klingelns ab. |
| Verpasst | Wird bis 60 min nachgeholt | Neustart über die Weckzeit hinweg, leerer Akku. |
| Schlummern | 5 min; vor der spätesten Weckzeit endet es spätestens an ihr | „Spätestens" soll wirklich gelten. |
| Ausschalten | Eine Sekunde halten | Schlaftrunkenes Tippen reicht nicht. |
| Niemand reagiert | 10 min klingeln, 5 min Pause, nach einer Stunde Ende | Akku schonen, trotzdem mehrere Versuche. |
| Ton | Eigener Klang in der App, nach 20 s Vibration | System-Klingeltöne sind vor der ersten Entsperrung nicht lesbar. |
| Direct Boot | Zustand im gerätegeschützten Speicher | Klingelt nach nächtlichem Neustart vor der PIN-Eingabe. |
| Messung | Beschleunigungssensor direkt statt Health Services | Funktioniert ohne Berechtigung und ohne Hersteller-Schlafmodell. |
| Messbeginn | „Gute Nacht" oder automatisch 90 min vor dem Fenster | Vergesslich sein darf nichts kosten; weniger Akku. |
| Puls | 45 s alle 5 min (im Fenster alle 2 min), standardmäßig aus | Optischer Sensor braucht viel Strom. Ab v0.3.0 siehe unten. |
| Handy | Reine Zugabe, zeigt nur von der Uhr bestätigte Zeiten als gültig | Kein Irrtum, wenn die Verbindung fehlt. |
| Konflikt Uhr/Handy | Neueste Änderung gewinnt | Einfach und nachvollziehbar. |
| targetSdk 35 | nicht 36 | Mit 36 ändern sich die Pulsberechtigungen; unnötiges Risiko. |
| Emulator | Läuft in GitHub Actions | In der Cloud-Umgebung gibt es kein KVM. |
| Testbuild `e2e` | Release-Code mit R8 plus Fernsteuerung | Getestet wird der optimierte Code, das Release enthält die Fernsteuerung nicht. |
| Signierung | Lokal signiert, künftig per Secrets in Actions | Der Zugang dieser Sitzung darf keine GitHub-Secrets anlegen. |
| Veröffentlichung | Letzter Klick bleibt bei dir | Tags und Releases sind für diese Sitzungsart gesperrt. Ein Workflow, der bei jedem Push veröffentlicht, hätte die Sperre nur umgangen. |
| Releases | v0.1.0 enthält alle fünf Punkte statt nur den Wecker | Sie wurden gleichzeitig fertig; veröffentlichen lässt sich ohnehin erst mit deinem Klick. |
| Weckbildschirm | Berechtigung „Über anderen Apps einblenden", per ADB erteilt | Android blockiert sonst den Start aus dem Hintergrund; die Vollbild-Benachrichtigung allein öffnete sich im Emulator nicht. |
| Display einschalten | Veraltete, aber wirksame Bildschirm-Wake-Lock-Funktion | Der Weckbildschirm soll ohne Berührung sichtbar sein. |
| Abhängigkeiten | Googles Spiegel von Maven Central zuerst | Maven Central drosselte einen CI-Lauf (HTTP 429). |
| Name | „Pix" als sichtbarer Name, App-ID und Dateinamen bleiben | Sonst wäre das Update eine neue App ohne deine Daten. |
| „Pixel-Style" | Google-Pixel-Design (Material 3 Expressive), nicht Pixel-Art | Passt zu Uhr und Handy; das Icon spielt mit kleinen Pixeln. |
| Schlafauswertung | Nur „ruhig / leicht bewegt / unruhig" | Schlafphasen lassen sich aus Bewegung allein nicht seriös ableiten. |
| Morgenbewertung | müde / okay / fit nach dem Ausschalten | Liefert die Daten für die Feinabstimmung, ohne Notizen zu führen. |
| Früh wecken (v0.2.1) | Schwelle sinkt im Fenster, eine Bewegung reicht früher | Nach der ersten echten Nacht: Die alte Regel war für ruhige Schläfer zu streng. |
| Puls (v0.3.0) | Weckt nach drei erhöhten Messungen auch allein, im Fenster durchgehend gemessen | Wunsch nach der ersten Nacht; hilft bei ruhigem Schlaf. |
| Schlafphasen | Aus Health Connect gelesen, nicht selbst berechnet | Google Health nutzt trainierte Modelle; Pix lernt daraus nur die Empfindlichkeit. |
| Wecktöne | Selbst erzeugt, in der App enthalten | Keine Lizenzfragen, auch vor der ersten Entsperrung abspielbar. |
| Mehrere Weckzeiten | Eine Zeit je Wochentag statt vieler einzelner Wecker | Deckt den Alltag ab und lässt den Weckerkern einfach und zuverlässig. |
| Reserve | Übergabe an die Uhr-App des Handys statt eigenem Handy-Wecker | Zwei unabhängige Programme sind die bessere Absicherung. |
| Wiederherstellen | Vorlieben ja, Weckzeit und Ein/Aus nein | Eine alte Sicherung darf nie heimlich den Wecker verstellen. |
| Lizenz | keine gewählt | Deine Entscheidung; ohne Lizenz gilt „alle Rechte vorbehalten". |
