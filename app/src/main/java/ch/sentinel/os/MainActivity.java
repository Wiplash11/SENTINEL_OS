package ch.sentinel.os;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Zeigt die Karte und versorgt sie mit den Daten der eingebauten Empfänger. */
public final class MainActivity extends Activity implements RemoteId.Melder {
    static final String HOST = "appassets.androidplatform.net", START = "https://" + HOST + "/index.html";
    private static final long TAKT = 250;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Sensoren s;
    private WebView w;
    private boolean sichtbar;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        s = Sensoren.von(this);
        webBauen();
        fragen();
    }

    private void fragen() {
        List<String> r = new ArrayList<>();
        Collections.addAll(r, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= 31) r.add(Manifest.permission.BLUETOOTH_SCAN);
        if (Build.VERSION.SDK_INT >= 33) Collections.addAll(r, Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.POST_NOTIFICATIONS);
        List<String> fehlt = new ArrayList<>();
        for (String p : r) if (!s.darf(p)) fehlt.add(p);
        if (!fehlt.isEmpty()) requestPermissions(fehlt.toArray(new String[0]), 1);
    }

    @Override public void onRequestPermissionsResult(int nr, String[] p, int[] e) {
        super.onRequestPermissionsResult(nr, p, e);
        s.neuStarten();
        if (!s.darf(Manifest.permission.ACCESS_FINE_LOCATION)) melde("Ohne genauen Standort gibt es keine Ortung und keine Drohnenerkennung");
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void webBauen() {
        w = new WebView(this);
        w.setBackgroundColor(0xFF020A06);
        WebSettings e = w.getSettings();
        e.setJavaScriptEnabled(true);
        e.setDomStorageEnabled(true);
        e.setAllowFileAccess(false);
        e.setAllowContentAccess(false);
        e.setTextZoom(100);
        w.addJavascriptInterface(new Bruecke(), "SentinelApp");
        w.setWebViewClient(new Netz());
        setContentView(w);
        w.loadUrl(START);
    }

    /** Vom Knopf in der Karte benutzt. Fremde Seiten werden nie in dieser Ansicht geladen. */
    private final class Bruecke {
        @JavascriptInterface public boolean wachtAktiv() { return WachDienst.aktiv; }
        @JavascriptInterface public void wacht(final boolean an) {
            h.post(new Runnable() {
                @Override public void run() {
                    if (an && !s.darf(Manifest.permission.ACCESS_FINE_LOCATION)) { fragen(); return; }
                    WachDienst.schalten(MainActivity.this, an);
                }
            });
        }
    }

    private final class Netz extends WebViewClient {
        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (!HOST.equals(u.getHost())) return null;
            String p = u.getPath() == null ? "/" : u.getPath();
            try {
                if (p.equals("/live")) {
                    double lat = Double.parseDouble(u.getQueryParameter("lat")), lon = Double.parseDouble(u.getQueryParameter("lon"));
                    String j = s.live(lat, lon, !"0".equals(u.getQueryParameter("netz")));
                    return antwort(200, "application/json", new ByteArrayInputStream(j.getBytes(StandardCharsets.UTF_8)));
                }
                if (p.equals("/satelliten")) return antwort(200, "application/json", new ByteArrayInputStream("{\"stand\":0,\"daten\":[]}".getBytes(StandardCharsets.UTF_8)));
                if (p.contains("..")) return leer();
                String n = p.equals("/") ? "index.html" : p.substring(1);
                return antwort(200, n.endsWith(".html") ? "text/html" : n.endsWith(".js") ? "text/javascript" : "application/octet-stream", getAssets().open(n));
            } catch (IOException | JSONException | RuntimeException e) {
                return leer();
            }
        }

        private WebResourceResponse leer() { return antwort(404, "text/plain", new ByteArrayInputStream(new byte[0])); }

        private WebResourceResponse antwort(int code, String art, InputStream in) {
            Map<String, String> k = Collections.singletonMap("Cache-Control", "no-store");
            return new WebResourceResponse(art, "utf-8", code, code == 200 ? "OK" : "Nicht gefunden", k, in);
        }

        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (HOST.equals(u.getHost())) return false;
            if ("https".equals(u.getScheme())) try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) { }
            return true;
        }

        @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            v.destroy();
            w = null;
            recreate();
            return true;
        }
    }

    private final Runnable takt = new Runnable() {
        @Override public void run() {
            JSONObject o = s.position();
            if (o != null) js("geo.position(" + o + ")");
            if (sichtbar) h.postDelayed(this, TAKT);
        }
    };

    private void js(String t) { if (w != null) w.evaluateJavascript("try{if(window.geo&&geo.status()){" + t + "}}catch(e){}", null); }

    private void melde(String t) { js("geo.meldung(" + JSONObject.quote(t) + ")"); }

    @SuppressWarnings("deprecation")
    @Override public void neu(RemoteId.Drohne d) {
        if (!d.hatOrt()) melde("Drohne erkannt: " + d.name() + ", noch ohne Position");
        Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createWaveform(new long[]{0, 180, 120, 180}, -1));
    }

    @Override protected void onStart() {
        super.onStart();
        sichtbar = true;
        s.anmelden();
        s.vordergrund(true);
        s.melden(this, true);
        if (w != null) w.onResume();
        takt.run();
    }

    @Override protected void onStop() {
        sichtbar = false;
        h.removeCallbacks(takt);
        s.melden(this, false);
        s.vordergrund(false);
        s.abmelden();
        if (w != null) w.onPause();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (w != null) { w.destroy(); w = null; }
        super.onDestroy();
    }
}
