package ch.sentinel.os;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Holt Live-Flugdaten (ADS-B). Höchstens eine Abfrage alle fünf Sekunden, mit Ersatzquelle. */
public final class Flugdaten {
    static final String[][] QUELLEN = {
            {"adsb.lol", "https://api.adsb.lol/v2/lat/%.4f/lon/%.4f/dist/40"},
            {"adsb.fi", "https://opendata.adsb.fi/api/v2/lat/%.4f/lon/%.4f/dist/40"}};
    private static final long TAKT = 5000, SPERRE = 60_000, ALT = 120_000;
    private final long[] gesperrt = new long[QUELLEN.length];
    private long geholt, stand;
    private double lat0 = 999, lon0 = 999;
    private boolean laedt;
    private JSONArray liste = new JSONArray();
    private String quelle, fehler;

    /** Antwortet sofort mit dem letzten Stand und lädt im Hintergrund nach, damit Drohnen nie auf das Internet warten. */
    public synchronized void eintragen(JSONObject ziel, final double lat, final double lon, boolean netz) throws JSONException {
        long jetzt = System.currentTimeMillis();
        boolean ortNeu = Math.abs(lat - lat0) > .1 || Math.abs(lon - lon0) > .1;
        if (netz && !laedt && (jetzt - geholt >= TAKT || ortNeu && jetzt - geholt > 1500)) {
            laedt = true;
            geholt = jetzt;
            new Thread(new Runnable() { @Override public void run() { laden(lat, lon); } }, "flugdaten").start();
        }
        boolean frisch = jetzt - stand < ALT;
        ziel.put("flugzeuge", frisch ? liste : new JSONArray());
        ziel.put("quelle", quelle == null || !frisch ? JSONObject.NULL : quelle);
        ziel.put("fehler", fehler == null ? JSONObject.NULL : fehler);
        ziel.put("stand", stand);
    }

    private void laden(double lat, double lon) {
        StringBuilder f = new StringBuilder();
        try {
            for (int i = 0; i < QUELLEN.length; i++) {
                long jetzt = System.currentTimeMillis();
                if (gesperrt[i] > jetzt) continue;
                try {
                    JSONArray neu = umwandeln(new JSONObject(hole(String.format(Locale.ROOT, QUELLEN[i][1], lat, lon))), QUELLEN[i][0], System.currentTimeMillis());
                    synchronized (this) {
                        liste = neu;
                        quelle = QUELLEN[i][0];
                        fehler = null;
                        stand = System.currentTimeMillis();
                        lat0 = lat;
                        lon0 = lon;
                    }
                    return;
                } catch (IOException | JSONException | RuntimeException e) {
                    gesperrt[i] = jetzt + SPERRE;
                    f.append(QUELLEN[i][0]).append(": ").append(e.getMessage()).append("; ");
                }
            }
            synchronized (this) { if (f.length() > 0) fehler = f.toString(); }
            for (int i = 0; i < gesperrt.length; i++) gesperrt[i] = Math.min(gesperrt[i], System.currentTimeMillis() + 15_000);
        } finally {
            synchronized (this) { laedt = false; }
        }
    }

    static JSONArray umwandeln(JSONObject roh, String quelle, long jetzt) throws JSONException {
        JSONArray ein = roh.optJSONArray("ac"), aus = new JSONArray();
        if (ein == null) ein = roh.optJSONArray("aircraft");
        if (ein == null) throw new JSONException("keine Flugzeugliste");
        for (int i = 0; i < ein.length(); i++) {
            JSONObject a = ein.optJSONObject(i);
            if (a == null || !a.has("lat") || !a.has("lon")) continue;
            boolean boden = "ground".equals(a.optString("alt_baro"));
            double fuss = boden ? 0 : a.optDouble("alt_geom", a.optDouble("alt_baro", 0));
            String name = a.optString("flight", "").trim();
            if (name.isEmpty()) name = a.optString("r", "");
            if (name.isEmpty()) name = a.optString("hex", "?").toUpperCase(Locale.ROOT);
            JSONObject o = new JSONObject();
            o.put("id", name);
            o.put("hex", a.optString("hex", name));
            o.put("typ", a.optString("t", a.optString("category", "–")));
            o.put("register", a.optString("r", ""));
            o.put("maschine", a.optString("desc", ""));
            o.put("lat", a.getDouble("lat"));
            o.put("lon", a.getDouble("lon"));
            o.put("hoehe", Math.round(fuss * .3048));
            o.put("boden", boden);
            o.put("tempo", a.optDouble("gs", 0) * 1.852);
            o.put("kurs", a.optDouble("track", a.optDouble("true_heading", 0)));
            o.put("steigen", a.optDouble("baro_rate", a.optDouble("geom_rate", 0)) * .00508);
            o.put("zeit", jetzt - Math.round(a.optDouble("seen_pos", 0) * 1000));
            o.put("quelle", "ADS-B, " + quelle);
            aus.put(o);
        }
        return aus;
    }

    static String hole(String adresse) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(adresse).openConnection();
        try {
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", "SENTINEL-OS/1.0 (privat)");
            c.setRequestProperty("Accept", "application/json");
            if (c.getResponseCode() != 200) throw new IOException("Antwort " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] b = new byte[16384];
                for (int n; (n = in.read(b)) > 0; ) {
                    o.write(b, 0, n);
                    if (o.size() > 8_000_000) throw new IOException("Antwort zu gross");
                }
                return new String(o.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            c.disconnect();
        }
    }
}
