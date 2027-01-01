package ch.sentinel.os;

import static org.junit.Assert.*;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

/** Erwartete Werte sind mit der freien Bibliothek aprslib abgeglichen. */
public class AprsTest {
    private static final String[][] FAELLE = {
            {"HB9AK-9>APRS,TCPIP*:!4722.33N/00832.59E>088/036/A=001350Unterwegs", "{\"id\": \"HB9AK-9\", \"typ\": \"Auto\", \"lat\": 47.372167, \"lon\": 8.543167, \"kurs\": 88, \"tempo\": 66.7, \"text\": \"Unterwegs\", \"quelle\": \"Amateurfunk APRS\", \"hoehe\": 411}"},
            {"HB9AK-9>APRS:=4722.33N/00832.59E>Test", "{\"id\": \"HB9AK-9\", \"typ\": \"Auto\", \"lat\": 47.372167, \"lon\": 8.543167, \"kurs\": 0, \"tempo\": 0.0, \"text\": \"Test\", \"quelle\": \"Amateurfunk APRS\"}"},
            {"DL1ABC-9>APRS:@092345z4745.12N/00910.01Ev271/055", "{\"id\": \"DL1ABC-9\", \"typ\": \"Lieferwagen\", \"lat\": 47.752, \"lon\": 9.166833, \"kurs\": 271, \"tempo\": 101.9, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\"}"},
            {"HB9XX-7>APRS:!4722.33N/00832.59E[088/036", null},
            {"HB9CMP>APRS:!/5L!!<*e7>7P[", "{\"id\": \"HB9CMP\", \"typ\": \"Auto\", \"lat\": 49.5, \"lon\": -72.750004, \"kurs\": 88, \"tempo\": 67.1, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\"}"},
            {"HB9BUS>APRS:/092345z\\5L!!<*e7k7P[x", "{\"id\": \"HB9BUS\", \"typ\": \"Lastwagen\", \"lat\": 49.5, \"lon\": -72.750004, \"kurs\": 88, \"tempo\": 67.1, \"text\": \"x\", \"quelle\": \"Amateurfunk APRS\"}"},
            {"HB9MIC-9>S140TU,WIDE1-1:`F[\u007fv,Jj/", "{\"id\": \"HB9MIC-9\", \"typ\": \"Gel\\u00e4ndewagen\", \"lat\": -31.674167, \"lon\": -142.0665, \"kurs\": 246, \"tempo\": 187.1, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\"}"},
            {"HB9MIC-9>T50SU7,WIDE1-1:`~5[sH;j/\"\"K=}", "{\"id\": \"HB9MIC-9\", \"typ\": \"Gel\\u00e4ndewagen\", \"lat\": 45.0595, \"lon\": 8.427167, \"kurs\": 31, \"tempo\": 137.0, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\", \"hoehe\": 2131}"},
            {"HB9MIC-9>T54YX0,WIDE1-1:`|E^ng?j/", "{\"id\": \"HB9MIC-9\", \"typ\": \"Gel\\u00e4ndewagen\", \"lat\": 45.83, \"lon\": 6.694333, \"kurs\": 135, \"tempo\": 50.0, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\"}"},
            {"HB9MIC-9>T72YR1,WIDE1-1:`\u007f@\\r{\u001cj/\"\"Am}", "{\"id\": \"HB9MIC-9\", \"typ\": \"Gel\\u00e4ndewagen\", \"lat\": 47.486833, \"lon\": 9.610667, \"kurs\": 100, \"tempo\": 127.8, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\", \"hoehe\": 1269}"},
            {"HB9MIC-9>T65RX6,WIDE1-1:`\u007f,\u001cuRIk/\"\"R,}", "{\"id\": \"HB9MIC-9\", \"typ\": \"Lastwagen\", \"lat\": 46.881, \"lon\": 9.266667, \"kurs\": 45, \"tempo\": 175.9, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\", \"hoehe\": 2751}"},
            {"HB9MIC-9>P04RXW,WIDE1-1:`+1#x+H>/\"\"^E}", "{\"id\": \"HB9MIC-9\", \"typ\": \"Auto\", \"lat\": 0.7145, \"lon\": -115.351167, \"kurs\": 144, \"tempo\": 224.1, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\", \"hoehe\": 3868}"},
            {"HB9MIC-9>T50QS0,WIDE1-1:`}*Vs|Yj/\"\"FP}", "{\"id\": \"HB9MIC-9\", \"typ\": \"Gel\\u00e4ndewagen\", \"lat\": 45.021667, \"lon\": 7.243, \"kurs\": 261, \"tempo\": 146.3, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\", \"hoehe\": 1695}"},
            {"HB9MIC-9>T64WX0,WIDE1-1:`}P}p+0k/", "{\"id\": \"HB9MIC-9\", \"typ\": \"Lastwagen\", \"lat\": 46.796667, \"lon\": 7.882833, \"kurs\": 120, \"tempo\": 75.9, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\"}"},
            {"HB9MIC-9>T51TU9,WIDE1-1:`~Ybs,^v/\"\"SH}", "{\"id\": \"HB9MIC-9\", \"typ\": \"Lieferwagen\", \"lat\": 45.243167, \"lon\": 8.028333, \"kurs\": 266, \"tempo\": 131.5, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\", \"hoehe\": 2870}"},
            {"HB9MIC-9>T52VQ1,WIDE1-1:`~W|mh(j/\"\"PL}", "{\"id\": \"HB9MIC-9\", \"typ\": \"Gel\\u00e4ndewagen\", \"lat\": 45.435167, \"lon\": 8.999333, \"kurs\": 212, \"tempo\": 31.5, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\", \"hoehe\": 2601}"},
            {"HB9MIC-9>R6506Q,WIDE1-1:`O@ht75j/\"\"\\W}", "{\"id\": \"HB9MIC-9\", \"typ\": \"Gel\\u00e4ndewagen\", \"lat\": -26.8435, \"lon\": -51.612667, \"kurs\": 325, \"tempo\": 151.9, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\", \"hoehe\": 3704}"},
            {"HB9MIC-9>T51XQ8,WIDE1-1:`|'\u001cqqGj/\"\"9D}", "{\"id\": \"HB9MIC-9\", \"typ\": \"Gel\\u00e4ndewagen\", \"lat\": 45.303, \"lon\": 6.183333, \"kurs\": 143, \"tempo\": 107.4, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\", \"hoehe\": 500}"},
            {"HB9MIC-9>T74XR2,WIDE1-1:`}*:l\\2k/", "{\"id\": \"HB9MIC-9\", \"typ\": \"Lastwagen\", \"lat\": 47.803667, \"lon\": 7.238333, \"kurs\": 22, \"tempo\": 11.1, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\"}"},
            {"HB9MIC-9>T74Q27,WIDE1-1:`&-Ot>&k/\"\"@r}", "{\"id\": \"HB9MIC-9\", \"typ\": \"Lastwagen\", \"lat\": 47.687833, \"lon\": 10.291833, \"kurs\": 10, \"tempo\": 153.7, \"text\": \"\", \"quelle\": \"Amateurfunk APRS\", \"hoehe\": 1183}"}};

    @Test public void fahrzeuge() throws JSONException {
        for (String[] f : FAELLE) {
            JSONObject a = Aprs.lesen(f[0]);
            if (f[1] == null) { assertNull(f[0], a); continue; }
            JSONObject b = new JSONObject(f[1]);
            assertNotNull(f[0], a);
            for (String k : new String[]{"id", "typ", "text"}) assertEquals(f[0], b.getString(k), a.getString(k));
            for (String k : new String[]{"lat", "lon"}) assertEquals(f[0], b.getDouble(k), a.getDouble(k), 2e-6);
            assertEquals(f[0], b.getDouble("kurs"), a.getDouble("kurs"), .01);
            assertEquals(f[0], b.getDouble("tempo"), a.getDouble("tempo"), .06);
            assertEquals(f[0], b.optInt("hoehe", -1), a.optInt("hoehe", -1));
        }
    }

    @Test public void unsinnWirdVerworfen() {
        for (String z : new String[]{"", ":", "A>B:", "HB9X>APRS:!4722", "HB9X>APRS:>nur Status ohne Ort", "HB9X>APRS:`abc", "# aprsc 2.1"}) assertNull(z, Aprs.lesen(z));
    }
}
