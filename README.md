# SENTINEL OS

3D-Lagekarte mit Live-Flugverkehr, Drohnenerkennung und eigener Ortung.

| Ordner | Inhalt |
|---|---|
| `app/` | Android-App (Java, ohne fremde Bibliotheken) |
| `einbau/` | Karte zum Einbauen in andere Tools, mit PC-Dienst. Anleitung: `einbau/LIESMICH.md` |
| `web/` | Quellcode der Karte. Bauen: `cd web && npm install && npm run build` |
| `.github/workflows/apk.yml` | baut bei jeder Änderung auf `main` eine neue APK |

## APK herunterladen
Rechts unter **Releases** die neuste `SENTINEL_OS.apk` antippen. Android 8 oder neuer.
Beim ersten Mal fragt Android, ob der Browser Apps installieren darf.

## Was die App empfängt
| Daten | Weg |
|---|---|
| Position, Tempo, Satelliten mit Signalstärke | GPS des Handys, ersatzweise Funknetz |
| Blickrichtung | Kompass, auf geografisch Nord korrigiert |
| Drohnen | Fernkennung (Remote ID) über Bluetooth 4 und 5, WLAN-Beacon (ab Android 11) und WLAN-NaN |
| Flugzeuge | adsb.lol, Ersatz adsb.fi, alle 5 Sekunden |
| Start, Ziel und Flugnummer | adsbdb.com, Ersatz Virtual Radar Server; Flugzeug antippen |
| Mobilfunkmasten | BAKOM (geo.admin.ch), ganze Schweiz |
| Fahrzeuge mit Funk | Amateurfunk APRS, 50 km Umkreis, nur Empfang |
| Karte, Gebäude, Luftbild | OpenStreetMap und swisstopo, einmal Geladenes bleibt offline verfügbar |

**Wachmodus** (linke Spalte, Luftraum): sucht auch bei ausgeschaltetem Bildschirm nach Drohnen und meldet neue. Braucht mehr Strom.

## Grenzen
- Erkannt werden nur Drohnen, die eine Fernkennung senden und in Funkreichweite sind. Keine Anzeige heisst nicht, dass keine Drohne da ist.
- Nicht jedes Handy empfängt alle Funkarten. Was dein Gerät kann, steht in der linken Spalte unter «Luftraum».
- Android erlaubt nur wenige WLAN-Suchläufe, deshalb dauert die Erkennung über WLAN-Beacon bis zu etwa 30 Sekunden.
- Der Standort des Piloten wird nicht ausgewertet.
- Flugrouten kommen aus Verzeichnissen und können falsch sein. Die Linie ist die Luftlinie, nicht der geflogene Weg.
- Als Funkfahrzeug erscheint nur, wer seine Position selbst über Amateurfunk aussendet. Polizei, Rettung, Taxi und CB-Funk sind nicht sichtbar.
- Nicht für Luftfahrt-Navigation oder sicherheitskritische Entscheide.
- Die Flugdaten von adsb.fi sind nur für private, nicht kommerzielle Nutzung.

## Updates ohne Neuinstallation
Android nimmt ein Update nur an, wenn es mit demselben Schlüssel signiert ist. Dafür unter
**Settings → Secrets and variables → Actions** zwei Secrets anlegen: `KEYSTORE_B64` und `KEYSTORE_PASSWORT`.
Ohne sie wird mit einem Wegwerf-Schlüssel signiert, und die alte Version muss vor jedem Update deinstalliert werden.

## Rechte
Karte © OpenStreetMap-Mitwirkende (ODbL), OpenMapTiles. Gebäude, Luftbild, Höhen © swisstopo. Mobilfunkanlagen © BAKOM.
