package io.github.izakbo.accueil;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.PowerManager;

/**
 * Appel à la prière même télé éteinte : une alarme exacte réveille la clé,
 * allume l'écran, ouvre l'accueil et lui demande de lancer l'adhan.
 */
public class AdhanReceiver extends BroadcastReceiver {

    public static final String ACTION = "io.github.izakbo.accueil.ADHAN";

    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (ACTION.equals(a)) {
            SharedPreferences sp = c.getSharedPreferences("pont", Context.MODE_PRIVATE);
            if (!"0".equals(sp.getString("admode", "1"))) {
                try {
                    PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
                    PowerManager.WakeLock w = pm.newWakeLock(PowerManager.FULL_WAKE_LOCK
                            | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "accueil:adhan");
                    w.acquire(6 * 60 * 1000L);
                } catch (Exception ignored) { }
                Intent m = new Intent(c, MainActivity.class);
                m.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                m.putExtra("adn", i.getStringExtra("n"));
                m.putExtra("adt", i.getStringExtra("t"));
                try { c.startActivity(m); } catch (Exception ignored) { }
            }
        }
        try { c.startService(new Intent(c, Veilleur.class)); } catch (Exception ignored) { }   // bouton Accueil, dès le démarrage
        planifier(c);   // après un adhan, un redémarrage ou une mise à jour : on programme le suivant
    }

    private static PendingIntent pi(Context c, int code, String n, String t) {
        Intent it = new Intent(ACTION);
        it.setComponent(new ComponentName(c, AdhanReceiver.class));
        it.putExtra("n", n);
        it.putExtra("t", t);
        return PendingIntent.getBroadcast(c, code, it, PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static void armer(Context c, int code, long quand, String n, String t) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent montrer = PendingIntent.getActivity(c, 9, new Intent(c, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT);
        am.setAlarmClock(new AlarmManager.AlarmClockInfo(quand, montrer), pi(c, code, n, t));
    }

    /** Test : déclenche un adhan « Dohr » dans N secondes. */
    public static void test(Context c, int secondes) {
        armer(c, 8, System.currentTimeMillis() + secondes * 1000L, "Dohr", "TEST");
    }

    /** Programme la prochaine alarme à partir de la liste « epoch|Nom|HH:MM;... » envoyée par la page. */
    public static void planifier(Context c) {
        SharedPreferences sp = c.getSharedPreferences("pont", Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if ("0".equals(sp.getString("admode", "1"))) { am.cancel(pi(c, 7, "", "")); return; }
        String plan = sp.getString("adplan", "");
        if (plan.length() == 0) return;
        long now = System.currentTimeMillis() + 2000, best = Long.MAX_VALUE;
        String bn = "", bt = "";
        for (String e : plan.split(";")) {
            String[] p = e.split("\\|");
            if (p.length < 3) continue;
            long ep;
            try { ep = Long.parseLong(p[0]); } catch (Exception x) { continue; }
            // si la liste est périmée, on recopie les mêmes heures les jours suivants
            for (int d = 0; d < 8 && ep <= now; d++) ep += 86400000L;
            if (ep > now && ep < best) { best = ep; bn = p[1]; bt = p[2]; }
        }
        if (best != Long.MAX_VALUE) armer(c, 7, best, bn, bt);
    }
}
