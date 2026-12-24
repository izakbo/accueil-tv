package io.github.izakbo.accueil;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Bouton Accueil de la télécommande : Fire OS ouvre toujours l'accueil d'Amazon.
 * On lit le journal du système (permission READ_LOGS donnée une fois par adb) :
 * dès que l'accueil Amazon est lancé par la touche Accueil, on ouvre le nôtre à sa place.
 */
public class Veilleur extends Service {

    private static Thread fil;
    private android.content.BroadcastReceiver reveil;

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (reveil == null) {
            // la clé se réveille (télé allumée) : on ouvre notre accueil, pas celui d'Amazon ni la dernière appli
            reveil = new android.content.BroadcastReceiver() {
                @Override public void onReceive(android.content.Context c, Intent x) {
                    android.util.Log.i("Veilleur", "réveil");
                    MainActivity.auPremierPlan(c);
                }
            };
            registerReceiver(reveil, new android.content.IntentFilter(Intent.ACTION_SCREEN_ON));
        }
        if (fil == null || !fil.isAlive()) {
            fil = new Thread(new Runnable() { public void run() { boucle(); } }, "veilleur");
            fil.setDaemon(true);
            fil.start();
        }
        return START_STICKY;
    }

    private void boucle() {

        while (true) {
            Process p = null;
            try {
                // -T 1 réaffiche la dernière ligne déjà écrite : on attend 1,5 s avant d'écouter, pour ne jamais rejouer un ancien appui
                p = Runtime.getRuntime().exec(new String[] { "logcat", "-v", "epoch", "-T", "1", "-s", "ActivityManager:I" });
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String l;
                long dernier = 0, debut = System.currentTimeMillis();
                while ((l = r.readLine()) != null) {
                    if (System.currentTimeMillis() - debut < 1500) continue;
                    if (l.contains("category.HOME") && l.contains("com.amazon.tv.launcher")) {
                        long now = System.currentTimeMillis();
                        // seulement un appui de maintenant (heure de la ligne à moins de 3 s)
                        try {
                            double t = Double.parseDouble(l.trim().split("\\s+")[0]);
                            if (Math.abs(now - t * 1000) > 3000) continue;
                        } catch (Exception x) { continue; }
                        if (now - dernier < 800) continue;
                        dernier = now;
                        // clé en veille : Fire OS prépare son accueil tout seul (10 min après la mise en veille).
                        // Ce n'est pas un appui : passer devant rallumait la clé. Au vrai réveil, SCREEN_ON s'en charge.
                        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
                        if (pm != null && !pm.isInteractive()) { android.util.Log.i("Veilleur", "en veille : rien"); continue; }
                        android.util.Log.i("Veilleur", "vu Accueil");
                        MainActivity.toucheAccueil();
                        MainActivity.auPremierPlan(this);
                        android.util.Log.i("Veilleur", "relance faite");
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (p != null) p.destroy();
            }
            try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
        }
    }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
