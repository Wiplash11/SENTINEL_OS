package ch.sentinel.os;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Prüfnachrichten stammen aus der offiziellen Bibliothek opendroneid-core-c. */
public class RemoteIdTest {
    static final String ID = "02123135383146345445535430313233343536373839000000",
            ORT = "12262432fde373351c685a3e056c0c990c2508000000000000",
            SCHNELL = "12250c23fd404e08ec60b320d66c0c990c2508000000000000",
            PAKET = "f21902" + ID + ORT, BEACON = "fa0bbc0d07" + PAKET, NAN = "07" + PAKET, BLE = "0d07" + ORT;

    static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }

    private final List<String> neu = new ArrayList<>();
    private final RemoteId r = new RemoteId(new RemoteId.Melder() {
        @Override public void neu(RemoteId.Drohne d) { neu.add(d.name()); }
    });

    private void pruefe(RemoteId.Drohne d) {
        assertEquals(47.3265123, d.lat, 1e-7);
        assertEquals(8.7972456, d.lon, 1e-7);
        assertEquals(216, d.kurs, 1);
        assertEquals(45, d.tempo, .01);
        assertEquals(-1.5, d.steigen, .01);
        assertEquals(612.5, d.hoehe, .01);
        assertEquals(42.5, d.hoeheGrund, .01);
    }

    @Test public void einzelneBluetoothNachrichten() {
        byte[] b = hex(BLE);
        assertTrue(r.empfangen("AA:BB:CC:DD:EE:01", b, RemoteId.bluetoothStart(b), -70, "bt", 1000));
        assertTrue(r.empfangen("AA:BB:CC:DD:EE:01", hex(ID), 0, -71, "bt", 1200));
        assertEquals(1, r.liste(2000).size());
        RemoteId.Drohne d = r.liste(2000).get(0);
        assertEquals("1581F4TEST0123456789", d.name());
        assertEquals(-71, d.rssi);
        pruefe(d);
    }

    @Test public void paketeUeberWlan() {
        byte[] b = hex(BEACON), n = hex(NAN);
        assertEquals(5, RemoteId.beaconStart(b));
        assertEquals(1, RemoteId.nanStart(n));
        assertTrue(r.empfangen("w", b, 5, 0, "wlan", 1000));
        assertTrue(r.empfangen("n", n, 1, 0, "nan", 1500));
        assertEquals("gleiche Kennung zählt einmal", 1, r.liste(2000).size());
        pruefe(r.liste(2000).get(0));
        assertEquals(1, neu.size());
    }

    @Test public void schnellUndSuedhalbkugel() {
        r.empfangen("s", hex(SCHNELL), 0, 0, "bt", 1);
        RemoteId.Drohne d = r.liste(2).get(0);
        assertEquals(-33.5, d.lat, 1e-6);
        assertEquals(-70.25, d.lon, 1e-6);
        assertEquals(324, d.tempo, 1.4);
        assertEquals(12, d.kurs, 1);
    }

    @Test public void verschwindetUndWirdSpaeterNeuGemeldet() {
        r.empfangen("a", hex(PAKET), 0, 0, "bt", 1000);
        assertTrue(r.liste(62_000).isEmpty());
        r.empfangen("a", hex(PAKET), 0, 0, "bt", 100_000);
        assertEquals(1, neu.size());
        r.liste(300_000);
        r.empfangen("a", hex(PAKET), 0, 0, "bt", 500_000);
        assertEquals(2, neu.size());
    }

    @Test public void unsinnStuerztNichtAb() {
        java.util.Random z = new java.util.Random(7);
        for (int i = 0; i < 20000; i++) {
            byte[] b = new byte[z.nextInt(260)];
            z.nextBytes(b);
            if (b.length > 2 && i % 2 == 0) { b[0] = (byte) 0xF2; b[1] = 25; }
            r.empfangen("z" + i % 50, b, 0, 0, "x", i);
            RemoteId.beaconStart(b); RemoteId.nanStart(b); RemoteId.bluetoothStart(b);
        }
        for (RemoteId.Drohne d : r.liste(20000)) if (d.hatOrt()) assertTrue(Math.abs(d.lat) <= 90 && Math.abs(d.lon) <= 180);
        assertFalse(r.empfangen("k", Arrays.copyOf(hex(ORT), 20), 0, 0, "x", 1));
    }
}
