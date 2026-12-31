package ch.sentinel.os;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wertet die Fernkennung von Drohnen aus (Remote ID, ASTM F3411 / EN 4709-002).
 * Ohne Android-Abhängigkeit, damit es sich auf jedem Rechner testen lässt.
 * Der Standort des Piloten wird bewusst nicht ausgewertet.
 */
public final class RemoteId {
    public static final int LAENGE = 25;
    private static final long VERGESSEN_MS = 60_000, NEU_NACH_MS = 300_000;

    public static final class Drohne {
        public String schluessel, id, quelle;
        public double lat = Double.NaN, lon = Double.NaN, kurs, tempo, steigen;
        public Double hoehe, hoeheGrund;
        public int rssi;
        public long zeit, zeitOrt;

        public boolean hatOrt() { return !Double.isNaN(lat); }

        public String name() {
            if (id != null) return id;
            String s = schluessel.replace(":", "");
            return "RID " + s.substring(Math.max(0, s.length() - 4));
        }
    }

    /** Wird gerufen, wenn eine Drohne neu auftaucht. */
    public interface Melder { void neu(Drohne d); }

    private final Map<String, Drohne> alle = new HashMap<>();
    private final Map<String, Long> gemeldet = new HashMap<>();
    private final Melder melder;

    public RemoteId(Melder melder) { this.melder = melder; }

    /** Nutzdaten ab der ersten Nachricht: eine Nachricht (25 Byte) oder ein Paket (Typ 0xF). */
    public boolean empfangen(String schluessel, byte[] b, int ab, int rssi, String quelle, long zeit) {
        if (b == null || ab < 0 || ab >= b.length) return false;
        boolean gut = false;
        Drohne neu = null;
        synchronized (this) {
            Drohne d = alle.get(schluessel);
            boolean angelegt = d == null;
            if (angelegt) { d = new Drohne(); d.schluessel = schluessel; }
            if ((b[ab] & 0xF0) == 0xF0) {
                if (b.length - ab < 3 || (b[ab + 1] & 0xFF) != LAENGE) return false;
                int n = Math.min(b[ab + 2] & 0xFF, 9);
                for (int i = 0; i < n; i++) gut |= nachricht(d, b, ab + 3 + i * LAENGE, zeit);
            } else {
                gut = nachricht(d, b, ab, zeit);
            }
            if (!gut) return false;
            d.rssi = rssi;
            d.quelle = quelle;
            d.zeit = Math.max(d.zeit, zeit);
            if (angelegt) alle.put(schluessel, d);
            // Erst melden, wenn Kennung oder Ort bekannt ist
            if (d.id != null || d.hatOrt()) {
                String name = d.name();
                Long letzte = gemeldet.get(name), roh = gemeldet.get(schluessel);
                long zuletzt = Math.max(letzte == null ? Long.MIN_VALUE / 2 : letzte, roh == null ? Long.MIN_VALUE / 2 : roh);
                if (zeit - zuletzt > NEU_NACH_MS) neu = d;
                gemeldet.put(name, zeit);
                gemeldet.put(schluessel, zeit);
            }
        }
        if (neu != null && melder != null) melder.neu(neu);
        return true;
    }

    private static boolean nachricht(Drohne d, byte[] b, int o, long zeit) {
        if (o + LAENGE > b.length) return false;
        int art = (b[o] & 0xF0) >> 4;
        if (art == 0) {                                     // Kennung
            int n = 0;
            while (n < 20 && b[o + 2 + n] != 0) n++;
            String s = new String(b, o + 2, n, StandardCharsets.US_ASCII).trim();
            int idArt = (b[o + 1] & 0xF0) >> 4;
            if (s.isEmpty() || idArt == 0) return true;
            for (int i = 0; i < s.length(); i++) if (s.charAt(i) < 32 || s.charAt(i) > 126) return true;
            if (d.id == null || idArt == 1) d.id = s;       // Seriennummer hat Vorrang
            return true;
        }
        if (art == 1) {                                     // Ort und Bewegung
            ByteBuffer p = ByteBuffer.wrap(b, o, LAENGE).slice().order(ByteOrder.LITTLE_ENDIAN);
            int lage = p.get(1);
            int la = p.getInt(5), lo = p.getInt(9);
            if (la == 0 && lo == 0) return true;            // Drohne hat noch kein GPS
            double lat = la / 1e7, lon = lo / 1e7;
            if (Math.abs(lat) > 90 || Math.abs(lon) > 180) return false;
            int richtung = p.get(2) & 0xFF, v = p.get(3) & 0xFF, s = p.get(4);
            int kurs = richtung + ((lage & 2) != 0 ? 180 : 0);
            d.lat = lat;
            d.lon = lon;
            d.kurs = kurs <= 360 ? kurs % 360 : 0;
            d.tempo = v == 255 ? 0 : ((lage & 1) == 0 ? v * .25 : v * .75 + 63.75) * 3.6;
            d.steigen = Math.abs(s) > 124 ? 0 : s * .5;
            int druck = p.getShort(13) & 0xFFFF, geo = p.getShort(15) & 0xFFFF, grund = p.getShort(17) & 0xFFFF;
            d.hoehe = geo != 0 ? (Double) (geo * .5 - 1000) : druck != 0 ? (Double) (druck * .5 - 1000) : null;
            d.hoeheGrund = grund != 0 ? (Double) (grund * .5 - 1000) : null;
            d.zeitOrt = zeit;
            return true;
        }
        return art >= 2 && art <= 5;                        // gültig, aber hier nicht ausgewertet
    }

    /** Aktuelle Drohnen; wechselt eine Drohne ihre Funkadresse, zählt der neuste Empfang. */
    public synchronized List<Drohne> liste(long jetzt) {
        Map<String, Drohne> nachName = new LinkedHashMap<>();
        for (Iterator<Drohne> i = alle.values().iterator(); i.hasNext(); ) {
            Drohne d = i.next();
            if (jetzt - d.zeit > VERGESSEN_MS) { i.remove(); continue; }
            Drohne da = nachName.get(d.name());
            if (da == null || (d.hatOrt() && (!da.hatOrt() || d.zeitOrt > da.zeitOrt))) nachName.put(d.name(), d);
        }
        for (Iterator<Long> i = gemeldet.values().iterator(); i.hasNext(); ) if (jetzt - i.next() > NEU_NACH_MS * 2) i.remove();
        return new ArrayList<>(nachName.values());
    }

    /** WLAN-Beacon: herstellerspezifischer Block FA-0B-BC, Typ 0x0D, Zähler, Paket. */
    public static int beaconStart(byte[] b) {
        return b.length > 5 && (b[0] & 0xFF) == 0xFA && (b[1] & 0xFF) == 0x0B && (b[2] & 0xFF) == 0xBC && b[3] == 0x0D ? 5 : -1;
    }

    /** WLAN-NaN: Zähler, dann Paket. */
    public static int nanStart(byte[] b) {
        if (b == null || b.length < 4) return -1;
        if ((b[1] & 0xF0) == 0xF0 && b[2] == LAENGE) return 1;
        return (b[0] & 0xF0) == 0xF0 && b[1] == LAENGE ? 0 : -1;
    }

    /** Bluetooth-Dienstdaten zu 0xFFFA: Kennbyte 0x0D, Zähler, Nachricht oder Paket. */
    public static int bluetoothStart(byte[] b) {
        return b != null && b.length > 2 && b[0] == 0x0D ? 2 : -1;
    }
}
