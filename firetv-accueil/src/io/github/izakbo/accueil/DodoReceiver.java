package io.github.izakbo.accueil;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.view.KeyEvent;

/**
 * Minuteur de sommeil : à l'heure dite, on met la lecture en pause (Netflix, YouTube...),
 * on revient à l'accueil et la page affiche « Bonne nuit » puis endort la clé.
 */
public class DodoReceiver extends BroadcastReceiver {

    public static final String ACTION = "io.github.izakbo.accueil.DODO";

    @Override
    public void onReceive(Context c, Intent i) {
        c.getSharedPreferences("pont", Context.MODE_PRIVATE).edit().putLong("dodo", 0).apply();
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE));
        } catch (Exception ignored) { }
        Intent m = new Intent(c, MainActivity.class);
        m.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        m.putExtra("dodo", true);
        try { c.startActivity(m); } catch (Exception ignored) { }
    }

    private static PendingIntent pi(Context c) {
        Intent it = new Intent(ACTION);
        it.setComponent(new ComponentName(c, DodoReceiver.class));
        return PendingIntent.getBroadcast(c, 11, it, PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** minutes > 0 : programme l'arrêt ; 0 : annule. Renvoie l'heure d'arrêt (ms) ou 0. */
    public static long regler(Context c, int minutes) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.cancel(pi(c));
        long fin = 0;
        if (minutes > 0) {
            fin = System.currentTimeMillis() + minutes * 60000L;
            am.setExact(AlarmManager.RTC_WAKEUP, fin, pi(c));
        }
        c.getSharedPreferences("pont", Context.MODE_PRIVATE).edit().putLong("dodo", fin).apply();
        return fin;
    }
}
