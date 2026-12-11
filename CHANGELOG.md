# Änderungen

## Unveröffentlicht

- TalkBack: Die Schalter (LED, KI-Kontrolle, Live-Anzeige, Alarme) sagen jetzt „Ein“ oder „Aus“ an. Bisher las TalkBack nur den Namen und „Schalter“ vor.

## 0.5.0

- Helles Farbschema: Die App folgt der Systemeinstellung (hell oder dunkel). Statusleiste und Startbildschirm passen sich an.
- Dialog „Druck abbrechen?“: Der Knopf, der den Druck abbricht, heißt jetzt „Druck abbrechen“ statt „Abbrechen“ – so wird er nicht mit „Dialog schließen“ verwechselt. Der Knopf in der Steuerung heißt genauso.
- Einrichtung: Die Hilfe zu Adresse und Token steht als zwei Schritte vor den Feldern. Neu: „Token aus Zwischenablage einfügen“.
- Beschriftungen mit sehr kleiner Schrift sind etwas größer.

## 0.4.0

- Live-Update für Android 16: Die Live-Anzeige erscheint als hervorgehobenes Live-Update – Fortschritt als Chip in der Statusleiste („42 %“ bzw. „Pause“), oben im Sperrbildschirm und mit dem neuen Fortschrittsbalken in Akzentfarbe. Hat man Live-Updates für Schichtwerk abgeschaltet, zeigt *Optionen → Benachrichtigungen* einen Knopf zur Einstellung. Auf älteren Android-Versionen bleibt es die gewohnte Benachrichtigung mit Fortschrittsbalken.
- Knöpfe direkt in der Live-Anzeige (alle Android-Versionen): **Pause** (auch am Sperrbildschirm, ohne Entsperren), **Fortsetzen** (nur entsperrt) und **Kamera**. Pause und Fortsetzen gehen genau einmal an Home Assistant – kein automatischer Wiederholversuch, Doppeltippen wird verworfen, bis der Drucker den neuen Zustand meldet steht „Pause angefordert …“ da. Klappt es nicht, kommt eine Meldung mit Grund.
- „Kamera“ holt ein aktuelles Bild und zeigt es als eigene, lautlose Benachrichtigung (mit „Neu laden“, verschwindet nach fünf Minuten). Am gesperrten Handy steht nur ein Hinweis, das Bild erst nach dem Entsperren.
- Wischt man die Live-Anzeige weg (ab Android 14 möglich), bleibt sie für diesen Druck weg, statt alle 15 Sekunden wiederzukommen. Beim nächsten Druck oder nach Aus- und Einschalten der Live-Anzeige ist sie wieder da.
- Klarere Fehlermeldungen von Home Assistant: Bei 404/405 steht statt „Adresse nicht gefunden“ jetzt der Hinweis, die Adresse nur bis zum Port einzutragen (ohne Pfad wie /lovelace). Bei 502, 503 und 504 – typisch für den Fernzugriff, während Home Assistant neu startet – heißt es „Home Assistant gerade nicht erreichbar … startet vielleicht neu“ statt nur „Fehler 502“.

## 0.3.0

- Befehle wie Pause, Fortsetzen oder Abbrechen werden nicht mehr doppelt geschickt: Bei einer Zeitüberschreitung nach dem Senden wiederholt die App sie nicht über die zweite Adresse, weil Home Assistant den ersten Versuch schon ausgeführt haben kann
- Live-Anzeige bei Verbindungsproblemen: Nach etwa einer Minute ohne Daten steht „Keine Verbindung seit HH:mm“ in der Anzeige; nach rund 10 Minuten beendet sie sich und meldet das einmal, statt endlos alle 15 Sekunden anzufragen. Wird das Token abgelehnt, hört sie sofort auf
- Widget zeigt die Uhrzeit des Stands, damit ein alter Stand auffällt
- Heim-WLAN: Unter *Optionen → Heim-WLAN* merkt sich die App dein WLAN. Danach geht das Token nur dort unverschlüsselt (http://) an die interne Adresse – in fremden WLANs mit gleichem Adressbereich (Hotel, Freunde) nimmt sie die externe Adresse oder bricht ab, statt das Token einem fremden Gerät zu schicken. Gilt genauso für den Prüfcode des Druckers. Tailscale-Adressen sind ausgenommen. Den WLAN-Namen gibt Android nur mit Standortrecht heraus; solange kein Heim-WLAN festgelegt ist, weist ein Hinweis darauf hin.
- Interne und externe Adresse: Die App erkennt jetzt selbst, ob das Handy im WLAN oder über mobile Daten ist, und nimmt gleich die passende Adresse – bisher wechselte sie erst, nachdem eine Anfrage gescheitert war. War eine Adresse gerade nicht erreichbar (z. B. im fremden WLAN), wird sie zwei Minuten lang nicht vorgezogen. Die Felder heißen jetzt „Interne Adresse (Heimnetz)“ und „Externe Adresse (unterwegs)“.
- Verbindungsfehler in klaren Worten: Antwortet unter der Adresse niemand (falscher Port, Home Assistant aus, anderes Netz), stand bisher eine englische Systemmeldung da. Jetzt: „Unter dieser Adresse antwortet niemand – Adresse und Port prüfen (meist :8123)“
- „Sichere Verbindung fehlgeschlagen“ nennt den häufigsten Grund: Eine Adresse ohne „http://“ wird als https versucht; im Heimnetz hilft „http://“ davor
- „Adresse nicht erreichbar“ heißt jetzt „Adresse nicht gefunden – Schreibweise prüfen“ (der Name ließ sich nicht auflösen)
- Token und Prüfcode werden bei der Eingabe verdeckt, mit „Zeigen“ zum Prüfen
- „Verbinden“ erst aktiv, wenn Adresse und Token eingetragen sind; Leerzeichen am Rand werden entfernt
- Jeder Reiter beginnt oben; die Zurück-Taste führt erst zum Druck-Reiter
- Schalter: die ganze Zeile ist antippbar
- Druck-Reiter ordnet sich nach Zustand: Beim Druck stehen Fortschritt, Kamera und Steuerung oben; im Leerlauf Temperaturen und Drucker, ohne ausgegraute Druckknöpfe
- LED, Luftfilter und „Status zurücksetzen“ in einem eigenen Kasten „Drucker“
- Optionen gegliedert in „Im Alltag“ und „Einrichtung“
- Klarere Anzeige, wenn keine Daten kommen
- Verlauf: „Erneut laden“ nach einem Fehler statt eines endlosen „Lade …“; Hinweis, woher der Verlauf kommt
- Alarm „Druck fertig“ statt „Druck gestoppt“ auch dann, wenn der Drucker nach dem Ende gleich auf „Bereit“ springt
- Hinweis bei fehlendem Direktzugang nennt den richtigen Reiter „Optionen“

## 0.2.0

- Neuer Signaturschlüssel mit Schlüsselrotation: Das Update installiert sich über die vorhandene App, ab Android 13 gilt danach nur noch der neue Schlüssel
- Releases nur noch gezielt (Tag `mobile-vX.Y.Z`) statt bei jedem Push; Updates am einfachsten über Obtainium
- Update-Hinweis ohne GitHub-Token; ein früher eingetragenes Token wird gelöscht
- Unverschlüsseltes HTTP nur noch zu Adressen im Heimnetz, sonst nur HTTPS
- Testversion „Schichtwerk Test“ (`de.uekala.schichtwerk.test`) läuft neben der echten App

## 0.1

- Versionen 0.1.1 bis 0.1.42, bei jedem Push automatisch veröffentlicht
