package ch.sentinel.os;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fahrzeuge mit Amateurfunk (APRS). Nur Empfang: Sichtbar ist, wer seine Position selbst aussendet. */
public final class Aprs {
    private static final String SERVER = "euro.aprs2.net";
    private static final int UMKREIS = 50;
    private static final long ALT = 30 * 60_000;
    private static final Pattern KURS = Pattern.compile("^(\\d{3})/(\\d{3})"), HOEHE = Pattern.compile("/A=(-?\\d{5,6})"), MIC_HOEHE = Pattern.compile("([!-{]{3})\\}");
    private final Map<String, JSONObject> liste = new HashMap<>();
    private final String name = "SNT" + (100 + new Random().nextInt(900));
    private volatile double lat = Double.NaN, lon;
    private volatile String status = "aus";
    private volatile Thread faden;
    private volatile Socket dose;

    public synchronized void start() {
        if (faden != null) return;
        status = "verbindet";
        faden = new Thread(new Runnable() { @Override public void run() { lauf(); } }, "aprs");
        faden.start();
    }

    public synchronized void stopp() {
        final Thread f = faden;
        final Socket s = dose;
        faden = null;
        status = "aus";
        if (f == null) return;
        f.interrupt();
        // Schliessen ist Netzarbeit und darf nicht im Anzeige-Faden laufen
        if (s != null) new Thread(new Runnable() { @Override public void run() { try { s.close(); } catch (IOException ignored) { } } }).start();
    }

    private void lauf() {
        Thread ich = Thread.currentThread();
        while (faden == ich) {
            try {
                if (Double.isNaN(lat)) { Thread.sleep(500); continue; }
                try (Socket s = new Socket()) {
                    dose = s;
                    s.connect(new InetSocketAddress(SERVER, 14580), 15_000);
                    s.setSoTimeout(60_000);
                    double a = lat, b = lon;
                    OutputStream o = s.getOutputStream();
                    senden(o, "user " + name + " pass -1 vers SENTINEL-OS 1.1 filter " + filter(a, b));
                    BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
                    for (String z; faden == ich && (z = r.readLine()) != null; ) {
                        status = "verbunden";
                        if (!z.startsWith("#")) merken(lesen(z));
                        if (Math.abs(lat - a) > .1 || Math.abs(lon - b) > .15) {
                            a = lat;
                            b = lon;
                            senden(o, "#filter " + filter(a, b));
                        }
                    }
                }
                throw new IOException("getrennt");
            } catch (InterruptedException e) {
                return;
            } catch (IOException | RuntimeException e) {
                if (faden != ich) return;
                status = "getrennt, neuer Versuch";
                try { Thread.sleep(20_000); } catch (InterruptedException x) { return; }
            }
        }
    }

    private static String filter(double a, double b) { return String.format(Locale.ROOT, "r/%.2f/%.2f/%d", a, b, UMKREIS); }

    private static void senden(OutputStream o, String t) throws IOException { o.write((t + "\r\n").getBytes(StandardCharsets.US_ASCII)); o.flush(); }

    private void merken(JSONObject f) {
        if (f == null) return;
        try { f.put("zeit", System.currentTimeMillis()); } catch (JSONException ignored) { return; }
        synchronized (liste) { liste.put(f.optString("id"), f); }
    }

    public void eintragen(JSONObject ziel, double a, double b) throws JSONException {
        lat = a;
        lon = b;
        JSONArray l = new JSONArray();
        long jetzt = System.currentTimeMillis();
        synchronized (liste) {
            for (Iterator<JSONObject> i = liste.values().iterator(); i.hasNext(); ) {
                JSONObject f = i.next();
                if (jetzt - f.optLong("zeit") > ALT) i.remove();
                else if (Math.abs(f.optDouble("lat") - a) < .6 && Math.abs(f.optDouble("lon") - b) < .9) l.put(f);
            }
        }
        ziel.put("fahrzeuge", l);
    }

    public String status() { return status; }

    private static String art(char s) {
        switch (s) {
            case '>': return "Auto";
            case 'j': return "Geländewagen";
            case 'k': return "Lastwagen";
            case 'v': return "Lieferwagen";
            case 'u': return "Sattelschlepper";
            case 'R': return "Wohnmobil";
            case 'U': return "Bus";
            case '<': return "Motorrad";
            default: return null;
        }
    }

    private static int b91(String t) { int n = 0; for (int i = 0; i < t.length(); i++) n = n * 91 + t.charAt(i) - 33; return n; }

    /** Liest eine APRS-Zeile; null, wenn es kein Fahrzeug mit Position ist. */
    static JSONObject lesen(String zeile) {
        int dp = zeile.indexOf(':'), gr = zeile.indexOf('>');
        if (gr < 1 || dp < gr) return null;
        String ruf = zeile.substring(0, gr), weg = zeile.substring(gr + 1, dp), d = zeile.substring(dp + 1), rest, text;
        if (d.length() < 9) return null;
        double la, lo, kurs = 0, tempo = 0;
        Double hoehe = null;
        char symbol, tafel, art = d.charAt(0);
        try {
            if (art == '`' || art == '\'') {
                String z = weg.split(",")[0].split("-")[0];
                if (z.length() != 6) return null;
                StringBuilder g = new StringBuilder();
                for (char q : z.toCharArray()) g.append(q == 'K' || q == 'L' || q == 'Z' ? '0' : q <= '9' ? q : (char) ('0' + q - (q < 'K' ? 'A' : 'P')));
                la = Integer.parseInt(g.substring(0, 2)) + Double.parseDouble(g.substring(2, 4) + "." + g.substring(4)) / 60;
                if (z.charAt(3) < 'P') la = -la;
                int[] o = new int[6];
                for (int i = 0; i < 6; i++) o[i] = d.charAt(i + 1) - 28;
                int grad = o[0] + (z.charAt(4) >= 'P' ? 100 : 0);
                if (grad >= 180 && grad <= 189) grad -= 80; else if (grad >= 190 && grad <= 199) grad -= 190;
                lo = grad + ((o[1] >= 60 ? o[1] - 60 : o[1]) + o[2] / 100.0) / 60;
                if (z.charAt(5) >= 'P') lo = -lo;
                int v = o[3] * 10 + o[4] / 10, k = o[4] % 10 * 100 + o[5];
                tempo = v >= 800 ? v - 800 : v;
                kurs = k >= 400 ? k - 400 : k;
                symbol = d.charAt(7);
                tafel = d.charAt(8);
                rest = d.substring(9);
                text = "";
                Matcher m = MIC_HOEHE.matcher(rest.substring(0, Math.min(5, rest.length())));
                if (m.find()) hoehe = b91(m.group(1)) - 10000.0;
            } else if (art == '!' || art == '=' || art == '/' || art == '@') {
                String p = d.substring(art == '!' || art == '=' ? 1 : 8);
                if (Character.isDigit(p.charAt(0))) {
                    String q = p.substring(0, 18).replace(' ', '5');
                    la = Integer.parseInt(q.substring(0, 2)) + Double.parseDouble(q.substring(2, 7)) / 60;
                    lo = Integer.parseInt(q.substring(9, 12)) + Double.parseDouble(q.substring(12, 17)) / 60;
                    if ("Ss".indexOf(q.charAt(7)) >= 0) la = -la;
                    if ("Ww".indexOf(q.charAt(17)) >= 0) lo = -lo;
                    tafel = p.charAt(8);
                    symbol = p.charAt(18);
                    rest = p.substring(19);
                    Matcher m = KURS.matcher(rest);
                    if (m.find()) { kurs = Integer.parseInt(m.group(1)); tempo = Integer.parseInt(m.group(2)); rest = rest.substring(7); }
                } else {
                    tafel = p.charAt(0);
                    symbol = p.charAt(9);
                    la = 90 - b91(p.substring(1, 5)) / 380926.0;
                    lo = -180 + b91(p.substring(5, 9)) / 190463.0;
                    int q = p.charAt(10);
                    if (q >= 33 && q <= 122 && (p.charAt(12) - 33 & 0x18) != 0x10) { kurs = (q - 33) * 4; tempo = Math.pow(1.08, p.charAt(11) - 33) - 1; }
                    rest = p.substring(13);
                }
                text = rest;
            } else return null;
        } catch (RuntimeException e) {
            return null;
        }
        String typ = art(symbol);
        if (typ == null || tafel != '/' && ">kuv".indexOf(symbol) < 0 || Math.abs(la) > 90 || Math.abs(lo) > 180 || la == 0 && lo == 0) return null;
        Matcher m = HOEHE.matcher(rest);
        if (m.find()) { hoehe = Integer.parseInt(m.group(1)) * .3048; text = text.replace(m.group(), ""); }
        text = text.replaceAll("[^ -~]", "").trim();
        try {
            JSONObject o = new JSONObject().put("id", ruf).put("typ", typ).put("lat", la).put("lon", lo).put("kurs", kurs % 360).put("tempo", tempo * 1.852)
                    .put("text", text.length() > 60 ? text.substring(0, 60) : text).put("quelle", "Amateurfunk APRS");
            if (hoehe != null) o.put("hoehe", Math.round(hoehe));
            return o;
        } catch (JSONException e) {
            return null;
        }
    }
}
