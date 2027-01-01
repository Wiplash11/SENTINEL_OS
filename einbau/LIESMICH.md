# GEO-3D: einbaubare Lagekarte

## Starten
1. Python 3.10 oder neuer installieren (python.org).
2. `START.bat` doppelklicken. Der Browser öffnet http://localhost:8787.
3. Standortfreigabe im Browser erlauben.

Beim ersten Start holt `START.bat` zwei Zusatzpakete (bleak für Bluetooth, pyserial für USB-Geräte).

## 24/7-Betrieb
- `AUTOSTART-EIN.bat` startet den Dienst bei jeder Windows-Anmeldung, `AUTOSTART-AUS.bat` schaltet das wieder ab. Optionen wie `--gps COM4` kannst du mitgeben.
- Stürzt der Dienst ab, startet er nach 5 Sekunden neu.
- Mit offenem Fenster kommen Flugdaten alle 5 Sekunden, ohne Fenster etwa jede halbe Minute.
- Der PC muss an sein und darf nicht in den Ruhezustand gehen.

## In ein anderes Tool einbauen
Weg A, Web-Tool, Electron, Tauri oder WebView2:

    <script src="region-zuerich.js"></script>   <!-- optional: Zürich ohne Internet -->
    <script src="geo3d.js"></script>
    <geo-3d dienst="http://localhost:8787" gps="geraet" style="height:700px"></geo-3d>

Weg B, per JavaScript: `const geo = GEO3D.einbauen('#karte', { dienst: 'http://localhost:8787' })`

Weg C, als iframe: `index.html?eltern=http://localhost:3000` und Befehle per postMessage:
`{ ziel: 'geo3d', befehl: 'ansicht', werte: ['himmel'], nr: 1 }`

Läuft das andere Tool nicht auf localhost, braucht der Dienst dessen Adresse:
`START.bat --erlaubt https://mein-tool.example`
Ein vollständiges Beispiel ist `beispiel-einbau.html`. Die Stile des anderen Tools und die Karte beeinflussen sich nicht.

## Einstellungen (Attribute)
| Attribut | Bedeutung |
|---|---|
| `dienst` | Adresse des Live-Dienstes, leer = gleiche Adresse wie die Seite |
| `gps="geraet"` | Position des Geräts verwenden |
| `lat`, `lon` | Startpunkt |
| `ansicht` | 2d, 3d, foto, gelaende, satellit, strasse, himmel |
| `basiskarte` | hybrid, vektor, luftbild, landeskarte, grau |
| `titel` | Name oben links |
| `takt` | Abfrage des Dienstes alle x Sekunden (Standard 5) |
| `kompakt` | nur die Karte, ohne Leisten |
| `qualitaet="niedrig"` | für schwächere Grafik |
| `offline` | startet ohne Netz |
| `flugdaten` | direkte Adresse einer aircraft.json, falls ohne Dienst |
| `kacheln`, `hoehen`, `gebaeude`, `baeume` | eigene Server; `gebaeude="aus"` schaltet die Ebene ab |

## Befehle
`ansicht(name)`, `basiskarte(name)`, `abstand(meter)`, `fotoanteil(0 bis 100)` (Regler Taktik/Foto im Stil hybrid), `ebene(name, {an, deckkraft})`, `geheZu(lat, lon)`, `suche(text)`, `route(lat, lon, name)`, `routeAbspielen()`, `routeLoeschen()`, `netz(true/false)`, `regionSpeichern(km)`, `meldung(text)`, `status()`

Ohne GPS: rechts unter «Objekt» auf «Standort» und dann in die Karte klicken.

Eigene Daten einspeisen:

    geo.position({ lat, lon, kurs, tempo, hoehe, genauigkeit })
    geo.personen([{ name: 'Anna', freund: true, lat, lon }])
    geo.luftraum([{ id, typ, lat, lon, hoehe, tempo, kurs, drohne: false }])

Tempo in km/h, Höhe in m ü. M. `luftraum` ohne laufenden Dienst verwenden, sonst überschreibt der Dienst die Werte.
    geo.fahrzeuge([{ id, typ, lat, lon, kurs, tempo, zeit, text }])

`waehle(id)` öffnet die Details zu einem Flugzeug, Fahrzeug oder Mast. `masten()` liefert die geladenen Mobilfunkanlagen.
Eigene Flugzeuge können `register`, `maschine`, `flugnummer`, `firma`, `von` und `nach` mitbringen (`von: { code, name, ort, lat, lon }`).

Ebenen: geb, str, num, hoe, kat, flu, lin (Fluglinien), dro, mob (Mobilfunkmasten), fah (Fahrzeuge mit Funk), ort

Ereignisse: `geo3d-bereit`, `-geladen`, `-auswahl`, `-klick`, `-route`, `-ansicht`, `-netz`, `-fehler`, `-drohne` (neue Drohne erkannt: Kennung, Ort, Entfernung, Richtung)

## Live-Daten
| Daten | Quelle | Takt |
|---|---|---|
| Flugzeuge | adsb.lol, Ersatz adsb.fi | 5 s |
| Flugzeuge ohne Internet | eigener ADS-B-Empfänger: `START.bat --empfaenger http://IP/data/aircraft.json` | 5 s |
| Start und Ziel eines Fluges | adsbdb.com, Ersatz Virtual Radar Server (GitHub), nur für das angeklickte Flugzeug | 1 Tag gespeichert |
| Mobilfunkmasten | BAKOM über geo.admin.ch, ganze Schweiz | nach 14 Tagen neu geholt |
| Fahrzeuge mit Funk | Amateurfunk APRS (euro.aprs2.net), 50 km Umkreis, nur Empfang. Abschalten: `START.bat --ohne-funkfahrzeuge` | laufend |
| Drohnen | Remote ID über Bluetooth des PCs, automatisch | laufend |
| Drohnen mit mehr Reichweite | USB-Empfänger mit JSON-Zeilen: `START.bat --drohnen COM5` | laufend |
| Position | Gerät oder USB-GPS: `START.bat --gps COM4` | laufend |
| Navigationssatelliten | CelesTrak-Bahndaten, mit USB-GPS die echten Empfangswerte | 2 h |
| Karte und Gebäude | OpenFreeMap (OpenStreetMap), nach 7 Tagen neu geholt | automatisch |
| Gebäude mit echten Dächern | swisstopo swissBUILDINGS3D | nach 60 Tagen neu geholt |
| Baumstandorte und Baumhöhen | swisstopo Vegetation | nach 60 Tagen neu geholt |
| Luftbild, Landeskarte, Kataster | swisstopo | beim Anzeigen |

Fällt eine Quelle aus, bleibt der letzte Stand kurz sichtbar und wird orange mit seinem Alter markiert.

## Drohnenmeldung
`geo.addEventListener('geo3d-drohne', e => console.log(e.detail))` meldet jede neu erkannte Drohne mit Kennung, Ort, Entfernung und Richtung.

## Grenzen
- Es gibt keine Modell-Daten. Fehlt eine Quelle, steht dort «Keine Daten» oder «Warte auf GPS».
- Drohnen: Ein allgemein zugänglicher Internet-Dienst mit allen Drohnen ist nicht angebunden. Erfasst wird nur, was in Funkreichweite eine Fernkennung sendet. Drohnen, die nur über WLAN senden, brauchen einen USB-Empfänger. Drohnen ohne Fernkennung bleiben unsichtbar.
- Der Standort des Drohnen-Piloten wird nicht ausgewertet.
- Flugrouten stammen aus Verzeichnissen, nicht vom Flugzeug selbst, und können falsch oder veraltet sein. Passt eine Route nicht zur Position, zeigt die Karte keine Linie. Die Linie ist die Luftlinie, nicht der geflogene Weg.
- Fahrzeuge mit Funk: nur Amateurfunker, die ihre Position selbst aussenden. Polizei, Rettung, Taxi und CB-Funk sind nicht sichtbar. Nach 30 Minuten ohne Meldung verschwindet ein Fahrzeug.
- Dachform, Lage und Höhe der Gebäude sind in der Schweiz echt (swisstopo), sobald sie einmal online geladen wurden. Fenster, Fassadenfarben und Baumform sind nachgebildet. Vorher und im Ausland: Umrisse aus OpenStreetMap, Dächer und fehlende Höhen geschätzt.
- Nicht für Navigation in der Luftfahrt oder sicherheitskritische Entscheide geeignet.
- adsb.fi ist nur für den privaten, nicht kommerziellen Gebrauch.

## Kosten
Keine. Alle Quellen laufen ohne Konto, API-Schlüssel und Zahlungsmittel. Google wird nicht verwendet.

## Rechte
Karte © OpenStreetMap-Mitwirkende (ODbL), OpenMapTiles. Höhen © swisstopo und Mapzen Terrain Tiles. Gebäude, Bäume, Luftbild und Landeskarte © swisstopo. Mobilfunkanlagen © BAKOM. Umrisse der Streckenkarte: Natural Earth. Der Hinweis unten rechts in der Karte muss sichtbar bleiben.
