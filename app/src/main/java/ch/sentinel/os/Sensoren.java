package ch.sentinel.os;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.wifi.WifiManager;
import android.net.wifi.aware.AttachCallback;
import android.net.wifi.aware.DiscoverySessionCallback;
import android.net.wifi.aware.PeerHandle;
import android.net.wifi.aware.SubscribeConfig;
import android.net.wifi.aware.WifiAwareManager;
import android.net.wifi.aware.WifiAwareSession;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.view.Display;
import android.view.Surface;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Alle Empfänger des Handys: GPS, Satelliten, Kompass und Drohnen-Fernkennung über Bluetooth und WLAN. */
@SuppressLint("MissingPermission") // wird vor jedem Zugriff mit darf() geprüft
public final class Sensoren {
    private static final ParcelUuid RID = ParcelUuid.fromString("0000fffa-0000-1000-8000-00805f9b34fb");
    private static final long BT_NEUSTART = 20 * 60_000, WLAN_TAKT = 31_000;
    private static Sensoren einzig;

    public static synchronized Sensoren von(Context c) {
        if (einzig == null) einzig = new Sensoren(c.getApplicationContext());
        return einzig;
    }

    private final Context c;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final LocationManager ortung;
    private final SensorManager sensoren;
    private final WifiManager wlan;
    private final Map<String, Long> wlanZeit = new HashMap<>();
    private final List<RemoteId.Melder> melder = new ArrayList<>();
    public final Flugdaten flug = new Flugdaten();
    public final Aprs funk = new Aprs();
    public final RemoteId drohnen = new RemoteId(new RemoteId.Melder() {
        @Override public void neu(final RemoteId.Drohne d) {
            h.post(new Runnable() { @Override public void run() { for (RemoteId.Melder m : new ArrayList<>(melder)) m.neu(d); } });
        }
    });

    private int nutzer;
    private boolean laeuft, vorn;
    private volatile Location ort;
    private volatile JSONArray satelliten = new JSONArray();
    private volatile long satellitenZeit;
    private volatile String btStatus = "aus", wlanStatus = "aus";
    private double kompass = Double.NaN;
    private BluetoothLeScanner scanner;
    private WifiAwareSession nan;

    private Sensoren(Context c) {
        this.c = c;
        ortung = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        sensoren = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        wlan = (WifiManager) c.getSystemService(Context.WIFI_SERVICE);
    }

    boolean darf(String recht) { return c.checkSelfPermission(recht) == PackageManager.PERMISSION_GRANTED; }

    private boolean darfOrt() { return darf(Manifest.permission.ACCESS_FINE_LOCATION); }

    public void melden(RemoteId.Melder m, boolean an) { melder.remove(m); if (an) melder.add(m); }

    /** App und Wachdienst teilen sich die Empfänger; erst wenn beide fertig sind, wird abgeschaltet. */
    public void anmelden() { if (nutzer++ == 0) start(); }

    public void abmelden() { if (nutzer > 0 && --nutzer == 0) stopp(); }

    public void neuStarten() { if (nutzer > 0) { stopp(); start(); } }

    /** Kompass braucht es nur bei sichtbarer App. */
    public void vordergrund(boolean an) {
        vorn = an;
        if (an) funk.start(); else funk.stopp();
        sensoren.unregisterListener(kompassHoerer);
        Sensor s = sensoren.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (an && s != null) sensoren.registerListener(kompassHoerer, s, SensorManager.SENSOR_DELAY_UI);
        if (!an) kompass = Double.NaN;
    }

    private void start() {
        if (laeuft) return;
        laeuft = true;
        IntentFilter f = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        f.addAction(LocationManager.PROVIDERS_CHANGED_ACTION);
        c.registerReceiver(empfaenger, f);
        gpsStart();
        btTakt.run();
        wlanTakt.run();
        nanStart();
    }

    private void stopp() {
        if (!laeuft) return;
        laeuft = false;
        h.removeCallbacks(btTakt);
        h.removeCallbacks(wlanTakt);
        try { c.unregisterReceiver(empfaenger); } catch (IllegalArgumentException ignored) { }
        try { ortung.removeUpdates(gps); ortung.removeUpdates(netz); ortung.unregisterGnssStatusCallback(gnss); } catch (RuntimeException ignored) { }
        btStopp();
        if (nan != null) { nan.close(); nan = null; }
        btStatus = wlanStatus = "aus";
    }

    private final BroadcastReceiver empfaenger = new BroadcastReceiver() {
        @Override public void onReceive(Context x, Intent i) {
            String a = i.getAction();
            if (WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(a)) wlanLesen();
            else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(a)) { h.removeCallbacks(btTakt); btTakt.run(); }
            else if (LocationManager.PROVIDERS_CHANGED_ACTION.equals(a)) { h.removeCallbacks(btTakt); btTakt.run(); }
        }
    };

    // ---------- Position ----------
    private abstract class Hoerer implements LocationListener {
        @Override public void onStatusChanged(String p, int s, Bundle b) { }
        @Override public void onProviderEnabled(String p) { }
        @Override public void onProviderDisabled(String p) { }
    }

    private final LocationListener gps = new Hoerer() {
        @Override public void onLocationChanged(Location l) { ort = l; }
    };
    /** Funknetz-Ortung nur, solange kein frisches GPS da ist (zum Beispiel im Gebäude). */
    private final LocationListener netz = new Hoerer() {
        @Override public void onLocationChanged(Location l) {
            Location o = ort;
            if (o == null || !LocationManager.GPS_PROVIDER.equals(o.getProvider()) || alter(o) > 15_000) ort = l;
        }
    };

    static long alter(Location l) { return (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1_000_000; }

    private void gpsStart() {
        if (!darfOrt()) return;
        List<String> da = ortung.getAllProviders();
        try {
            if (da.contains(LocationManager.GPS_PROVIDER)) {
                ortung.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, gps, Looper.getMainLooper());
                ortung.registerGnssStatusCallback(gnss, h);
            }
            if (da.contains(LocationManager.NETWORK_PROVIDER)) ortung.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000, 0, netz, Looper.getMainLooper());
        } catch (SecurityException ignored) { }
    }

    private final GnssStatus.Callback gnss = new GnssStatus.Callback() {
        @Override public void onSatelliteStatusChanged(GnssStatus s) {
            JSONArray a = new JSONArray();
            for (int i = 0; i < s.getSatelliteCount(); i++) {
                if (s.getElevationDegrees(i) <= 0) continue;
                try {
                    a.put(new JSONObject().put("n", netzName(s.getConstellationType(i)) + s.getSvid(i)).put("az", s.getAzimuthDegrees(i))
                            .put("el", s.getElevationDegrees(i)).put("snr", s.getCn0DbHz(i)));
                } catch (JSONException ignored) { }
            }
            satelliten = a;
            satellitenZeit = System.currentTimeMillis();
        }
    };

    private static String netzName(int k) {
        switch (k) {
            case GnssStatus.CONSTELLATION_GPS: return "G";
            case GnssStatus.CONSTELLATION_GALILEO: return "E";
            case GnssStatus.CONSTELLATION_GLONASS: return "R";
            case GnssStatus.CONSTELLATION_BEIDOU: return "C";
            case GnssStatus.CONSTELLATION_QZSS: return "J";
            default: return "S";
        }
    }

    private final SensorEventListener kompassHoerer = new SensorEventListener() {
        private final float[] m = new float[9], n = new float[9], w = new float[3];
        @Override public void onAccuracyChanged(Sensor s, int g) { }
        @SuppressWarnings("deprecation")
        @Override public void onSensorChanged(SensorEvent e) {
            SensorManager.getRotationMatrixFromVector(m, e.values);
            Display d = ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay();
            int x = SensorManager.AXIS_X, y = SensorManager.AXIS_Y;
            switch (d.getRotation()) {
                case Surface.ROTATION_90: x = SensorManager.AXIS_Y; y = SensorManager.AXIS_MINUS_X; break;
                case Surface.ROTATION_180: x = SensorManager.AXIS_MINUS_X; y = SensorManager.AXIS_MINUS_Y; break;
                case Surface.ROTATION_270: x = SensorManager.AXIS_MINUS_Y; y = SensorManager.AXIS_X; break;
                default: break;
            }
            SensorManager.remapCoordinateSystem(m, x, y, n);
            if (Math.abs(n[7]) > .7f) {                    // Handy aufrecht: Blick durch das Gerät
                SensorManager.remapCoordinateSystem(n.clone(), SensorManager.AXIS_X, SensorManager.AXIS_Z, n);
            }
            SensorManager.getOrientation(n, w);
            double g = Math.toDegrees(w[0]);
            if (Double.isNaN(kompass)) kompass = g;
            kompass += (((g - kompass) % 360 + 540) % 360 - 180) * .15;
        }
    };

    /** Für die Karte; null, solange keine frische Position da ist. */
    public JSONObject position() {
        Location l = ort;
        if (l == null || alter(l) > 20_000) return null;
        try {
            JSONObject o = new JSONObject().put("lat", l.getLatitude()).put("lon", l.getLongitude())
                    .put("genauigkeit", l.hasAccuracy() ? l.getAccuracy() : 30).put("tempo", l.hasSpeed() ? l.getSpeed() * 3.6 : 0);
            if (l.hasBearing() && l.getSpeed() > 2) o.put("kurs", l.getBearing());
            else if (!Double.isNaN(kompass)) {
                float ab = new GeomagneticField((float) l.getLatitude(), (float) l.getLongitude(), (float) l.getAltitude(), System.currentTimeMillis()).getDeclination();
                o.put("kurs", ((kompass + ab) % 360 + 360) % 360);
            }
            return o;
        } catch (JSONException e) {
            return null;
        }
    }

    // ---------- Drohnen über Bluetooth 4 und 5 ----------
    private final Runnable btTakt = new Runnable() {
        @Override public void run() {
            btStopp();
            btStatus = btStart();
            if (laeuft) h.postDelayed(this, btStatus.startsWith("hört zu") ? BT_NEUSTART : 15_000);
        }
    };

    private String btStart() {
        if (Build.VERSION.SDK_INT >= 31 && !darf(Manifest.permission.BLUETOOTH_SCAN)) return "nicht erlaubt";
        if (!darfOrt()) return "braucht Standortfreigabe";
        if (!ortung.isProviderEnabled(LocationManager.GPS_PROVIDER) && !ortung.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return "Standort ist ausgeschaltet";
        BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (a == null) return "nicht vorhanden";
        if (!a.isEnabled()) return "ist ausgeschaltet";
        scanner = a.getBluetoothLeScanner();
        if (scanner == null) return "nicht bereit";
        boolean weit = a.isLeCodedPhySupported() && a.isLeExtendedAdvertisingSupported();
        ScanSettings.Builder s = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY);
        if (weit) s.setLegacy(false).setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED);
        List<ScanFilter> f = Collections.singletonList(new ScanFilter.Builder().setServiceData(RID, new byte[]{0x0D}).build());
        try {
            scanner.startScan(f, s.build(), bt);
        } catch (RuntimeException e) {
            return "Fehler";
        }
        return weit ? "hört zu (4 und 5)" : "hört zu (nur 4)";
    }

    private void btStopp() {
        if (scanner == null) return;
        try { scanner.stopScan(bt); } catch (RuntimeException ignored) { }
        scanner = null;
    }

    private final ScanCallback bt = new ScanCallback() {
        @Override public void onScanResult(int art, ScanResult r) { lesen(r); }
        @Override public void onBatchScanResults(List<ScanResult> l) { for (ScanResult r : l) lesen(r); }
        @Override public void onScanFailed(int f) { btStatus = "Suche fehlgeschlagen (" + f + ")"; h.removeCallbacks(btTakt); h.postDelayed(btTakt, 35_000); }
        private void lesen(ScanResult r) {
            ScanRecord s = r.getScanRecord();
            byte[] b = s == null ? null : s.getServiceData(RID);
            int ab = RemoteId.bluetoothStart(b);
            if (ab > 0) drohnen.empfangen(r.getDevice().getAddress(), b, ab, r.getRssi(), "Fernkennung, Bluetooth", System.currentTimeMillis());
        }
    };

    // ---------- Drohnen über WLAN-Beacon (Android 11+) ----------
    private final Runnable wlanTakt = new Runnable() {
        @SuppressWarnings("deprecation")
        @Override public void run() {
            if (Build.VERSION.SDK_INT < 30) wlanStatus = nan != null ? "hört zu (NaN)" : "braucht Android 11";
            else if (!darfOrt()) wlanStatus = "nicht erlaubt";
            else if (wlan == null || !(wlan.isWifiEnabled() || wlan.isScanAlwaysAvailable())) wlanStatus = "ist ausgeschaltet";
            else { wlan.startScan(); wlanLesen(); wlanStatus = nan != null ? "hört zu (Beacon alle 31 s, NaN)" : "hört zu (alle 31 s)"; }
            if (laeuft) h.postDelayed(this, WLAN_TAKT);
        }
    };

    private void wlanLesen() {
        if (Build.VERSION.SDK_INT < 30 || !darfOrt()) return;
        try {
            for (android.net.wifi.ScanResult r : wlan.getScanResults()) {
                Long alt = wlanZeit.get(r.BSSID);
                if (alt != null && alt >= r.timestamp) continue;
                for (android.net.wifi.ScanResult.InformationElement e : r.getInformationElements()) {
                    if (e.getId() != 221) continue;
                    ByteBuffer p = e.getBytes();
                    byte[] b = new byte[p.remaining()];
                    p.get(b);
                    int ab = RemoteId.beaconStart(b);
                    if (ab < 0) continue;
                    if (wlanZeit.size() > 500) wlanZeit.clear();
                    wlanZeit.put(r.BSSID, r.timestamp);
                    long zeit = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - r.timestamp / 1000);
                    drohnen.empfangen(r.BSSID, b, ab, r.level, "Fernkennung, WLAN", zeit);
                }
            }
        } catch (SecurityException ignored) { }
    }

    // ---------- Drohnen über WLAN-NaN ----------
    private void nanStart() {
        if (!c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE) || !darfOrt()) return;
        if (Build.VERSION.SDK_INT >= 33 && !darf(Manifest.permission.NEARBY_WIFI_DEVICES)) return;
        WifiAwareManager w = (WifiAwareManager) c.getSystemService(Context.WIFI_AWARE_SERVICE);
        if (w == null || !w.isAvailable()) return;
        try {
            w.attach(new AttachCallback() {
                @Override public void onAttached(WifiAwareSession s) {
                    if (!laeuft) { s.close(); return; }
                    nan = s;
                    try {
                        s.subscribe(new SubscribeConfig.Builder().setServiceName("org.opendroneid.remoteid").build(), new DiscoverySessionCallback() {
                            @Override public void onServiceDiscovered(PeerHandle p, byte[] info, List<byte[]> filter) {
                                int ab = RemoteId.nanStart(info);
                                if (ab >= 0) drohnen.empfangen("nan" + p.hashCode(), info, ab, 0, "Fernkennung, WLAN-NaN", System.currentTimeMillis());
                            }
                        }, h);
                    } catch (SecurityException ignored) { }
                }
            }, h);
        } catch (SecurityException ignored) { }
    }

    // ---------- Antwort für die Karte (gleiches Format wie der PC-Dienst) ----------
    public String live(double lat, double lon, boolean netz) throws JSONException {
        JSONObject o = new JSONObject();
        flug.eintragen(o, lat, lon, netz);
        funk.eintragen(o, lat, lon);
        long jetzt = System.currentTimeMillis();
        JSONArray a = new JSONArray();
        int ohne = 0;
        for (RemoteId.Drohne d : drohnen.liste(jetzt)) {
            if (!d.hatOrt()) { ohne++; continue; }
            JSONObject q = new JSONObject().put("id", d.name()).put("typ", "Remote ID").put("lat", d.lat).put("lon", d.lon).put("kurs", d.kurs)
                    .put("tempo", d.tempo).put("steigen", d.steigen).put("zeit", d.zeitOrt).put("quelle", d.quelle).put("ellipsoid", true);
            if (d.hoehe != null) q.put("hoehe", d.hoehe);
            if (d.hoeheGrund != null) q.put("hoehe_grund", d.hoeheGrund);
            if (d.rssi != 0) q.put("rssi", d.rssi);
            a.put(q);
        }
        o.put("drohnen", a).put("ohneOrt", ohne);
        o.put("empfaenger", new JSONObject().put("bluetooth", btStatus).put("wlan", wlanStatus).put("aprs", funk.status()));
        if (jetzt - satellitenZeit < 10_000) o.put("sats", satelliten);
        return o.toString();
    }
}
