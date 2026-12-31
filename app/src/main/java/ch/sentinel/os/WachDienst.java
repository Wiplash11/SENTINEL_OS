package ch.sentinel.os;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Wachmodus: hört weiter auf Drohnen, wenn der Bildschirm aus ist, und meldet neue. */
public final class WachDienst extends Service implements RemoteId.Melder {
    static volatile boolean aktiv;
    private static final String AUS = "aus", LEISE = "wache", LAUT = "drohne";
    private int nr = 10;

    static void schalten(Context c, boolean an) {
        Intent i = new Intent(c, WachDienst.class);
        if (an) c.startForegroundService(i); else c.stopService(i);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && AUS.equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        NotificationManager m = getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel(LEISE, "Wachmodus", NotificationManager.IMPORTANCE_LOW));
        m.createNotificationChannel(new NotificationChannel(LAUT, "Neue Drohne", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent aus = PendingIntent.getService(this, 1, new Intent(this, WachDienst.class).setAction(AUS), PendingIntent.FLAG_IMMUTABLE);
        Notification n = bau(LEISE, "Wachmodus aktiv", "Suche nach Drohnen mit Fernkennung").setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Ausschalten", aus).build()).build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION); else startForeground(1, n);
        } catch (RuntimeException e) {                       // Standortfreigabe fehlt
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!aktiv) {
            aktiv = true;
            Sensoren.von(this).anmelden();
            Sensoren.von(this).melden(this, true);
        }
        return START_NOT_STICKY;
    }

    @Override public void neu(RemoteId.Drohne d) {
        String text = d.hoeheGrund != null ? Math.round(d.hoeheGrund) + " m über Grund, " + d.quelle : d.quelle;
        getSystemService(NotificationManager.class).notify(nr++, bau(LAUT, "Drohne erkannt: " + d.name(), text).setAutoCancel(true).build());
    }

    private Notification.Builder bau(String kanal, String titel, String text) {
        PendingIntent auf = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, kanal).setSmallIcon(R.drawable.ic_melden).setContentTitle(titel).setContentText(text).setContentIntent(auf);
    }

    @Override public void onDestroy() {
        if (aktiv) {
            aktiv = false;
            Sensoren.von(this).melden(this, false);
            Sensoren.von(this).abmelden();
        }
        super.onDestroy();
    }
}
