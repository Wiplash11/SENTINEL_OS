package ch.sentinel.os;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

public class FlugdatenTest {
    private static final String AC = "[{\"hex\":\"4b1801\",\"flight\":\"SWR438A \",\"r\":\"HB-JDD\",\"t\":\"A20N\",\"alt_baro\":2700,\"gs\":138.0,\"track\":137.06,\"lat\":47.521409,\"lon\":8.482361,\"seen_pos\":0.359},"
            + "{\"hex\":\"4b0002\",\"r\":\"HB-JCB\",\"t\":\"BCS3\",\"alt_baro\":\"ground\",\"gs\":0.0,\"lat\":47.455898,\"lon\":8.557469},{\"hex\":\"ohneort\"}]";

    @Test public void beideFormate() throws JSONException {
        for (String k : new String[]{"ac", "aircraft"}) {
            JSONArray a = Flugdaten.umwandeln(new JSONObject("{\"" + k + "\":" + AC + "}"), "test", 1_000_000);
            assertEquals(2, a.length());
            JSONObject f = a.getJSONObject(0);
            assertEquals("SWR438A", f.getString("id"));
            assertEquals(823, f.getInt("hoehe"));
            assertEquals(255.6, f.getDouble("tempo"), .1);
            assertEquals(999_641, f.getLong("zeit"));
            assertEquals("HB-JCB", a.getJSONObject(1).getString("id"));
            assertTrue(a.getJSONObject(1).getBoolean("boden"));
        }
    }

    @Test(expected = JSONException.class) public void fremdeAntwortIstEinFehler() throws JSONException {
        Flugdaten.umwandeln(new JSONObject("{\"msg\":\"x\"}"), "test", 1);
    }
}
