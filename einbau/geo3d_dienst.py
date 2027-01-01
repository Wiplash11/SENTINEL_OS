#!/usr/bin/env python3
"""GEO-3D Live-Dienst: liefert das Tool aus und sammelt laufend Live-Daten.

  Flugzeuge  Internet (adsb.lol, Ersatz adsb.fi) und optional eigener ADS-B-Empfaenger
  Drohnen    Remote ID ueber Bluetooth dieses PCs (Paket "bleak") und/oder USB-Empfaenger
  Position   optional USB-GPS (NMEA)
  Fahrzeuge  Amateurfunk APRS: nur Stationen, die ihre Position selbst aussenden (nur Empfang)

Start:  python geo3d_dienst.py [--port 8787] [--empfaenger http://.../aircraft.json]
                               [--drohnen COM5] [--gps COM4] [--erlaubt http://localhost:3000]
Laeuft nur auf diesem PC (127.0.0.1). Standort des Drohnen-Piloten wird bewusst nicht ausgewertet.
"""
import argparse, csv, io, json, os, random, re, socket, struct, sys, threading, time, urllib.request
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

QUELLEN = [("adsb.lol", "https://api.adsb.lol/v2/lat/{lat:.4f}/lon/{lon:.4f}/dist/{nm}"),
           ("adsb.fi", "https://opendata.adsb.fi/api/v2/lat/{lat:.4f}/lon/{lon:.4f}/dist/{nm}")]
TAKT, LOCK = 5.0, threading.Lock()
drohnen, status, gps = {}, {"bluetooth": "aus", "usb": "aus", "gps": "aus", "aprs": "aus"}, {}
flug = {"zeit": 0, "ort": None, "liste": [], "quelle": None, "fehler": None}
sperre = {}
letzter = {"ort": None, "anfrage": 0}
satelliten = {"stand": 0, "versuch": 0, "daten": []}
BAHN = "https://celestrak.org/NORAD/elements/gp.php?GROUP=GNSS&FORMAT=CSV"
sicht = {}


def hole(url, t=6):
    r = urllib.request.Request(url, headers={"User-Agent": "GEO-3D/1.0 (privat)", "Accept": "application/json"})
    with urllib.request.urlopen(r, timeout=t) as a:
        return json.loads(a.read())


def zahl(v, std=0.0):
    try:
        return float(v)
    except (TypeError, ValueError):
        return std


def umwandeln(roh, quelle, jetzt):
    aus = []
    for a in roh.get("ac") or roh.get("aircraft") or []:
        if a.get("lat") is None or a.get("lon") is None:
            continue
        boden = a.get("alt_baro") == "ground"
        ft = 0 if boden else zahl(a.get("alt_geom"), zahl(a.get("alt_baro")))
        name = (a.get("flight") or "").strip() or a.get("r") or str(a.get("hex", "?")).upper()
        aus.append({"hex": str(a.get("hex", name)), "id": name, "typ": a.get("t") or a.get("category") or "–",
                    "register": a.get("r") or "", "maschine": a.get("desc") or "",
                    "lat": a["lat"], "lon": a["lon"], "hoehe": round(ft * .3048), "boden": boden,
                    "tempo": round(zahl(a.get("gs")) * 1.852, 1), "kurs": zahl(a.get("track"), zahl(a.get("true_heading"))),
                    "steigen": round(zahl(a.get("baro_rate"), zahl(a.get("geom_rate"))) * .00508, 1),
                    "zeit": int((jetzt - zahl(a.get("seen_pos"))) * 1000), "quelle": quelle})
    return aus


def flugdaten(lat, lon, netz, empfaenger):
    """Eine Abfrage je Takt, egal wie viele Fenster offen sind."""
    with LOCK:
        jetzt = time.time()
        ort = (round(lat, 1), round(lon, 1), netz)
        if jetzt - flug["zeit"] < TAKT and flug["ort"] == ort:
            return dict(flug)
        liste, namen, fehler = {}, [], []
        if netz:
            for name, url in QUELLEN:
                if sperre.get(name, 0) > jetzt:
                    continue
                try:
                    for a in umwandeln(hole(url.format(lat=lat, lon=lon, nm=40)), name, time.time()):
                        liste[a["hex"]] = a
                    namen.append(name)
                    break
                except Exception as e:  # naechste Quelle versuchen
                    sperre[name] = jetzt + 30
                    fehler.append(f"{name}: {e}")
        if empfaenger:
            try:
                for a in umwandeln(hole(empfaenger, 3), "eigener Empfänger", time.time()):
                    if a["hex"] not in liste or a["zeit"] >= liste[a["hex"]]["zeit"]:
                        liste[a["hex"]] = a
                namen.append("eigener Empfänger")
            except Exception as e:
                fehler.append(f"Empfänger: {e}")
        if namen:
            flug.update(zeit=jetzt, ort=ort, liste=list(liste.values()), quelle=" + ".join(namen), fehler=None, stand=int(jetzt * 1000))
        else:
            flug.update(zeit=jetzt, ort=ort, quelle=None, fehler="; ".join(fehler) or "keine Quelle")
        return dict(flug)


def bahndaten():
    """Bahndaten der Navigationssatelliten, hoechstens alle 2 Stunden (Regel von CelesTrak)."""
    datei = "satelliten.json"
    if not satelliten["daten"] and os.path.exists(datei):
        try:
            with open(datei, encoding="utf-8") as f:
                satelliten.update(json.load(f))
        except (OSError, ValueError):
            pass
    jetzt = time.time()
    if jetzt - max(satelliten["stand"] / 1000, satelliten["versuch"]) < 7300:
        return
    satelliten["versuch"] = jetzt - 6700             # bei Netzfehler nach 10 Minuten erneut
    try:
        r = urllib.request.Request(BAHN, headers={"User-Agent": "GEO-3D/1.0 (privat)"})
        with urllib.request.urlopen(r, timeout=20) as a:
            d = list(csv.DictReader(io.StringIO(a.read().decode("utf-8"))))
        if d and "MEAN_MOTION" in d[0]:
            satelliten.update(daten=d, stand=int(jetzt * 1000))
            with open(datei, "w", encoding="utf-8") as f:
                json.dump({"stand": satelliten["stand"], "daten": d}, f)
    except Exception as e:
        if getattr(e, "code", 0):                    # vom Server abgelehnt: volle 2 Stunden warten
            satelliten["versuch"] = jetzt
        print("Bahndaten:", e, file=sys.stderr)


def dauerbetrieb(empfaenger):
    """Laeuft 24/7: haelt die Daten auch ohne offenes Fenster aktuell."""
    datei = "letzter-ort.json"
    try:
        with open(datei) as f:
            letzter["ort"] = json.load(f)
    except (OSError, ValueError):
        pass
    gemerkt = letzter["ort"]
    while True:
        try:
            bahndaten()
            o = [gps["lat"], gps["lon"]] if gps.get("lat") is not None and not letzter["anfrage"] else letzter["ort"]
            if o and time.time() - letzter["anfrage"] > 30:
                flugdaten(o[0], o[1], True, empfaenger)
            if letzter["ort"] and letzter["ort"] != gemerkt:
                gemerkt = letzter["ort"]
                with open(datei, "w") as f:
                    json.dump(gemerkt, f)
        except Exception as e:
            print("Dauerbetrieb:", e, file=sys.stderr)
        time.sleep(30)


# ---------- Remote ID (ASTM F3411 / EN 4709-002) ----------
def melde(key, **w):
    with LOCK:
        d = drohnen.setdefault(key, {"id": "RID " + key[-5:].replace(":", ""), "typ": "Remote ID", "quelle": "Remote ID"})
        d.update({k: v for k, v in w.items() if v is not None})
        d["zeit"] = int(time.time() * 1000)


def rid_nachricht(key, m, quelle):
    if len(m) < 25:
        return
    art = m[0] >> 4
    if art == 0:                                     # Kennung
        s = bytes(m[2:22]).split(b"\0")[0].decode("ascii", "ignore").strip()
        if s:
            melde(key, id=s, quelle=quelle)
    elif art == 1:                                   # Ort und Bewegung
        st = m[1]
        lat, lon = struct.unpack_from("<ii", bytes(m), 5)
        if not lat and not lon:
            return
        druck, geo, hoch = struct.unpack_from("<HHH", bytes(m), 13)
        kurs = m[2] + (180 if st & 2 else 0)
        v = m[3] * .25 if not st & 1 else m[3] * .75 + 63.75
        steig = struct.unpack_from("b", bytes(m), 4)[0] * .5
        h = geo * .5 - 1000 if geo else druck * .5 - 1000 if druck else None
        melde(key, lat=lat / 1e7, lon=lon / 1e7, kurs=kurs if kurs < 361 else 0, tempo=0 if m[3] == 255 else round(v * 3.6, 1),
              steigen=0 if abs(steig) > 62 else steig, hoehe=h, ellipsoid=True, hoehe_grund=hoch * .5 - 1000 if hoch else None, quelle=quelle)


def rid_daten(key, d, quelle):
    """d = Nutzdaten ab der ersten Nachricht (25 Byte oder Paket 0xF)."""
    if d and d[0] >> 4 == 0xF and len(d) >= 3:
        g, n = d[1], d[2]
        for i in range(n if g == 25 else 0):
            rid_nachricht(key, d[3 + i * 25:28 + i * 25], quelle)
    else:
        rid_nachricht(key, d[:25], quelle)


def bluetooth():
    try:
        import asyncio
        from bleak import BleakScanner
    except ImportError:
        status["bluetooth"] = "Paket bleak fehlt"
        return
    uuid = "0000fffa-0000-1000-8000-00805f9b34fb"

    def fund(ger, adv):
        d = adv.service_data.get(uuid)
        if d and len(d) > 2 and d[0] == 0x0D:        # 0x0D = Open Drone ID, danach Zaehler
            rid_daten(ger.address, d[2:], "Remote ID, Bluetooth")

    async def lauf():
        while True:
            try:
                async with BleakScanner(fund):
                    status["bluetooth"] = "hört zu"
                    while True:
                        await asyncio.sleep(30)
            except Exception as e:
                status["bluetooth"] = "nicht verfügbar: " + str(e)[:80]
                await asyncio.sleep(20)
    asyncio.run(lauf())


def aus_json(j):
    """JSON-Zeile eines USB-Empfaengers; gaengige Feldnamen werden erkannt."""
    def f(*n):
        for k in n:
            if j.get(k) not in (None, ""):
                return j[k]
    lat, lon = f("lat", "drone_lat", "latitude"), f("lon", "lng", "drone_long", "drone_lon", "longitude")
    if lat is None or lon is None or (zahl(lat) == 0 and zahl(lon) == 0):
        return False
    key = str(f("mac", "id", "basic_id", "uas_id", "serial") or "usb")
    melde(key, id=str(f("basic_id", "uas_id", "id", "serial") or "RID " + key[-5:]), lat=zahl(lat), lon=zahl(lon),
          hoehe=zahl(f("alt", "altitude", "drone_altitude", "hoehe"), None), kurs=zahl(f("heading", "track", "kurs", "direction")),
          tempo=zahl(f("tempo_kmh"), zahl(f("speed", "speed_ms")) * 3.6), quelle="Remote ID, USB-Empfänger")
    return True


# ---------- Fahrzeuge mit Funk (Amateurfunk APRS) ----------
FAHRZEUG = {">": "Auto", "j": "Geländewagen", "k": "Lastwagen", "v": "Lieferwagen", "u": "Sattelschlepper", "R": "Wohnmobil", "U": "Bus", "<": "Motorrad"}
fahrzeuge = {}


def b91(t):
    n = 0
    for z in t:
        n = n * 91 + ord(z) - 33
    return n


def aprs_lesen(zeile):
    """Eine APRS-Zeile lesen. Liefert None, wenn es kein Fahrzeug mit Position ist."""
    kopf, trenn, d = zeile.partition(":")
    ruf, _, weg = kopf.partition(">")
    if not trenn or not weg or len(d) < 9:
        return None
    kurs = tempo = hoehe = None
    try:
        if d[0] in "`'":                                       # Mic-E: Breite steckt im Zielfeld
            z = weg.split(",")[0].split("-")[0]
            if len(z) != 6:
                return None
            g = ["0" if c in "KLZ" else c if c.isdigit() else str(ord(c) - (65 if c < "K" else 80)) for c in z]
            lat = int(g[0] + g[1]) + float(g[2] + g[3] + "." + g[4] + g[5]) / 60
            lat = lat if z[3] >= "P" else -lat
            o = [ord(c) - 28 for c in d[1:7]]
            grad = o[0] + (100 if z[4] >= "P" else 0)
            grad -= 80 if 180 <= grad <= 189 else 190 if 190 <= grad <= 199 else 0
            lon = grad + ((o[1] - 60 if o[1] >= 60 else o[1]) + o[2] / 100) / 60
            lon = -lon if z[5] >= "P" else lon
            v, k = o[3] * 10 + o[4] // 10, o[4] % 10 * 100 + o[5]
            tempo, kurs = v - 800 if v >= 800 else v, k - 400 if k >= 400 else k
            symbol, tafel, rest = d[7], d[8], d[9:]
            m = re.search(r"([!-{]{3})}", rest[:5])
            if m:
                hoehe = b91(m[1]) - 10000
        elif d[0] in "!=/@":
            p = d[1:] if d[0] in "!=" else d[8:]
            if p[0].isdigit():                                 # Klartext
                q = p[:18].replace(" ", "5")
                lat, lon = int(q[:2]) + float(q[2:7]) / 60, int(q[9:12]) + float(q[12:17]) / 60
                lat, lon = -lat if q[7] in "Ss" else lat, -lon if q[17] in "Ww" else lon
                tafel, symbol, rest = p[8], p[18], p[19:]
                m = re.match(r"(\d{3})/(\d{3})", rest)
                if m:
                    kurs, tempo, rest = int(m[1]), int(m[2]), rest[7:]
            else:                                              # gepackt
                tafel, symbol, rest = p[0], p[9], p[13:]
                lat, lon = 90 - b91(p[1:5]) / 380926, -180 + b91(p[5:9]) / 190463
                if 33 <= ord(p[10]) <= 122 and (ord(p[12]) - 33) & 0x18 != 0x10:
                    kurs, tempo = (ord(p[10]) - 33) * 4, 1.08 ** (ord(p[11]) - 33) - 1
        else:
            return None
    except (IndexError, ValueError):
        return None
    if symbol not in FAHRZEUG or tafel != "/" and symbol not in ">kuv" or abs(lat) > 90 or abs(lon) > 180 or not lat and not lon:
        return None
    m = re.search(r"/A=(-?\d{5,6})", rest)
    if m:
        hoehe, rest = int(m[1]) * .3048, rest.replace(m[0], "")
    a = {"id": ruf, "typ": FAHRZEUG[symbol], "lat": round(lat, 6), "lon": round(lon, 6), "kurs": (kurs or 0) % 360, "tempo": round((tempo or 0) * 1.852, 1),
         "text": "".join(c for c in rest if " " <= c <= "~").strip()[:60] if d[0] not in "`'" else "", "quelle": "Amateurfunk APRS"}
    if hoehe is not None:
        a["hoehe"] = round(hoehe)
    return a


def aprs(server, km=50):
    """Hört im weltweiten APRS-Netz mit, gefiltert auf die Umgebung. Sendet nie eine Position."""
    name = "GEO%d" % random.randint(100, 999)
    while True:
        o = letzter["ort"]
        if not o:
            time.sleep(1)
            continue
        try:
            with socket.create_connection((server, 14580), timeout=15) as s:
                s.settimeout(60)                               # der Server meldet sich alle 20 s
                s.sendall(f"user {name} pass -1 vers GEO-3D 1.1 filter r/{o[0]:.2f}/{o[1]:.2f}/{km}\r\n".encode())
                puffer = b""
                while True:
                    n = s.recv(4096)
                    if not n:
                        raise OSError("getrennt")
                    status["aprs"] = "verbunden"
                    *zeilen, puffer = (puffer + n).split(b"\n")
                    puffer = puffer[-2000:]
                    for z in zeilen:
                        f = None if z.startswith(b"#") else aprs_lesen(z.decode("latin-1").rstrip("\r"))
                        if f:
                            with LOCK:
                                fahrzeuge[f["id"]] = {**f, "zeit": int(time.time() * 1000)}
                    neu = letzter["ort"]
                    if abs(neu[0] - o[0]) > .1 or abs(neu[1] - o[1]) > .15:
                        o = neu
                        s.sendall(f"#filter r/{o[0]:.2f}/{o[1]:.2f}/{km}\r\n".encode())
        except OSError as e:
            status["aprs"] = "getrennt, neuer Versuch"
            print("APRS:", e, file=sys.stderr)
            time.sleep(20)


def nmea(z):
    t = z.split("*")[0].split(",")
    def grad(w, r, n):
        g = float(w[:n]) + float(w[n:]) / 60
        return -g if r in "SW" else g
    try:
        if t[0][3:] == "RMC" and t[2] == "A":
            gps.update(lat=grad(t[3], t[4], 2), lon=grad(t[5], t[6], 3), tempo=zahl(t[7]) * 1.852, zeit=int(time.time() * 1000))
            if t[8] and gps["tempo"] > 1.5:
                gps["kurs"] = float(t[8])
        elif t[0][3:] == "GSV":
            k = {"GP": "G", "GA": "E", "GL": "R", "GB": "C", "BD": "C"}.get(t[0][1:3], "")
            for i in range(4, len(t) - 3, 4):
                if t[i] and t[i + 1] and t[i + 2]:
                    sicht[k + t[i]] = {"n": k + t[i], "el": int(t[i + 1]), "az": int(t[i + 2]), "snr": int(t[i + 3] or 0), "t": time.time()}
            gps["sats"] = [v for v in sicht.values() if time.time() - v["t"] < 15]
        elif t[0][3:] == "GGA" and t[6] not in ("", "0"):
            gps.update(hoehe=zahl(t[9]), genauigkeit=round(max(2.5, zahl(t[8], 2) * 4), 1), satelliten=int(zahl(t[7])))
    except (IndexError, ValueError):
        pass


def seriell(port, baud, name, zeile):
    try:
        import serial
    except ImportError:
        status[name] = "Paket pyserial fehlt"
        return
    while True:
        try:
            with serial.Serial(port, baud, timeout=2) as s:
                status[name] = "verbunden " + port
                while True:
                    z = s.readline().decode("utf-8", "ignore").strip()
                    if z:
                        zeile(z)
        except Exception as e:
            status[name] = f"{port} getrennt"
            time.sleep(3)


def json_zeile(z):
    if z.startswith("{"):
        try:
            aus_json(json.loads(z))
        except ValueError:
            pass


class Dienst(SimpleHTTPRequestHandler):
    args = None

    def log_message(self, *a):
        pass

    def erlaubt(self):
        o = self.headers.get("Origin")
        return o if o and (o in self.args.erlaubt or urlparse(o).hostname in ("localhost", "127.0.0.1")) else None

    def antwort(self, code, daten):
        b = json.dumps(daten, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def end_headers(self):
        self.send_header("Cache-Control", "no-cache")
        if self.erlaubt():
            self.send_header("Access-Control-Allow-Origin", self.erlaubt())
            self.send_header("Vary", "Origin")
        super().end_headers()

    def do_GET(self):
        if (self.headers.get("Host") or "").split(":")[0] not in ("localhost", "127.0.0.1"):
            return self.antwort(403, {"fehler": "nur lokal"})
        u = urlparse(self.path)
        if u.path == "/satelliten":
            return self.antwort(200, {"stand": satelliten["stand"], "daten": satelliten["daten"]})
        if u.path != "/live":
            return super().do_GET()
        q = parse_qs(u.query)
        try:
            lat, lon = float(q["lat"][0]), float(q["lon"][0])
            assert abs(lat) <= 90 and abs(lon) <= 180
        except (KeyError, ValueError, AssertionError):
            return self.antwort(400, {"fehler": "lat und lon fehlen"})
        letzter.update(ort=[round(lat, 2), round(lon, 2)], anfrage=time.time())
        f = flugdaten(lat, lon, q.get("netz", ["1"])[0] != "0", self.args.empfaenger)
        jetzt = time.time() * 1000
        with LOCK:
            for k in [k for k, d in drohnen.items() if jetzt - d["zeit"] > 60000]:
                del drohnen[k]
            d = [dict(v) for v in drohnen.values() if "lat" in v]
            for k in [k for k, f2 in fahrzeuge.items() if jetzt - f2["zeit"] > 1800000]:
                del fahrzeuge[k]
            w = [dict(v) for v in fahrzeuge.values() if abs(v["lat"] - lat) < .6 and abs(v["lon"] - lon) < .9]
        return self.antwort(200, {"flugzeuge": f["liste"] if f["quelle"] or jetzt - f.get("stand", 0) < 120000 else [], "quelle": f["quelle"], "stand": f.get("stand"),
                                  "fehler": f["fehler"], "drohnen": d, "fahrzeuge": w, "empfaenger": status,
                                  "gps": gps if gps.get("lat") is not None and jetzt - gps["zeit"] < 10000 else None})


def main():
    p = argparse.ArgumentParser(description="GEO-3D Live-Dienst")
    p.add_argument("--port", type=int, default=8787)
    p.add_argument("--empfaenger", help="Adresse der aircraft.json eines eigenen ADS-B-Empfaengers")
    p.add_argument("--drohnen", help="COM-Port eines Remote-ID-Empfaengers (JSON-Zeilen)")
    p.add_argument("--gps", help="COM-Port einer USB-GPS-Maus (NMEA)")
    p.add_argument("--gps-baud", type=int, default=9600)
    p.add_argument("--erlaubt", action="append", default=[], help="Adresse des Tools, in dem GEO-3D eingebaut ist")
    p.add_argument("--ohne-bluetooth", action="store_true")
    p.add_argument("--ohne-funkfahrzeuge", action="store_true", help="kein Empfang von Amateurfunk-Fahrzeugen (APRS)")
    p.add_argument("--aprs", default="euro.aprs2.net", help=argparse.SUPPRESS)
    a = p.parse_args()
    Dienst.args = a
    os.chdir(os.path.dirname(os.path.abspath(__file__)))
    los = lambda f, *w: threading.Thread(target=f, args=w, daemon=True).start()
    if not a.ohne_bluetooth:
        status["bluetooth"] = "startet"
        los(bluetooth)
    if not a.ohne_funkfahrzeuge:
        status["aprs"] = "verbindet"
        los(aprs, a.aprs)
    if a.drohnen:
        los(seriell, a.drohnen, 115200, "usb", json_zeile)
    if a.gps:
        los(seriell, a.gps, a.gps_baud, "gps", nmea)
    los(dauerbetrieb, a.empfaenger)
    s = ThreadingHTTPServer(("127.0.0.1", a.port), Dienst)
    print(f"GEO-3D läuft: http://localhost:{a.port}   (Beenden: Strg+C)")
    try:
        s.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
