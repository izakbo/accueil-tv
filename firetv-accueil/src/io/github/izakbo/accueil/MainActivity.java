package io.github.izakbo.accueil;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Base64;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Écran d'accueil à grandes tuiles pour Fire TV.
 * La page (assets/index.html) affiche le dock ; ce pont Java lui donne
 * la liste des applis installées et ouvre l'appli choisie.
 */
public class MainActivity extends Activity {

    private WebView web;
    private BroadcastReceiver appsReceiver;
    /** images déjà converties : paquet + date de mise à jour -> data URI */
    private final Map<String, String[]> imageCache = new HashMap<String, String[]>();

    /** Ramène l'accueil devant n'importe quelle appli (téléphone, bouton Accueil). */
    /** l'écran d'accueil en cours (pour lui parler sans attendre) */
    private static volatile MainActivity ici;

    /** Fire TV, vrai appui sur Accueil : la page ferme la caméra ou la fenêtre ouverte.
     *  Appel direct : après la touche Accueil, Fire OS retarde de 5 s les startActivity des applis. */
    static void toucheAccueil() {
        MainActivity m = ici;
        if (m != null) m.js("window.boutonAccueil&&boutonAccueil()");
    }

    static void auPremierPlan(Context c) {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            for (android.app.ActivityManager.AppTask t : am.getAppTasks()) {
                try { t.moveToFront(); } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
        Intent m = new Intent(c, MainActivity.class);
        m.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        try { c.startActivity(m); } catch (Exception ignored) { }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (GUEST) { AdbLocal.init(this); AdbLocal.preparer(); }   // demande l'accord ADB une seule fois
        ici = this;
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);          // la page fait 1920 px de large...
        s.setLoadWithOverviewMode(true);     // ...et la télé la met à l'échelle de l'écran
        s.setSupportZoom(false);
        web.setBackgroundColor(Color.BLACK);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                pageOk = true;
                if (pendAd != null) {
                    final String c = pendAd;
                    pendAd = null;
                    v.postDelayed(new Runnable() { public void run() { js(c); } }, 2500);
                }
            }
        });
        web.setWebChromeClient(new android.webkit.WebChromeClient());   // pour la fenêtre « mot de passe Wi-Fi »
        web.addJavascriptInterface(new Pont(), "Android");
        web.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        setContentView(web);
        web.requestFocus();
        web.loadUrl("file:///android_asset/index.html");

        // une appli installée ou désinstallée : le dock se met à jour tout seul
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        appsReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                js("window.onAppsChanged&&onAppsChanged()");
            }
        };
        registerReceiver(appsReceiver, f);
        // état des lampes envoyé par Home Assistant : am broadcast -a io.github.izakbo.accueil.ETAT --es id light.x --es s on
        registerReceiver(etatReceiver, new IntentFilter("io.github.izakbo.accueil.ETAT"));
        demarrerServeur();
        try { startService(new Intent(this, Veilleur.class)); } catch (Exception ignored) { }
        adhanIntent(getIntent());
        ouvrirIntent(getIntent());
    }

    private boolean pageOk = false;
    private String pendAd = null;

    /** Réveil par l'alarme de prière : on demande à la page de lancer l'adhan. */
    private void adhanIntent(Intent i) {
        if (i != null && i.getBooleanExtra("dodo", false)) {
            i.removeExtra("dodo");
            if (pageOk) js("window.dodoNow&&dodoNow()"); else pendAd = "window.dodoNow&&dodoNow()";
            return;
        }
        if (i == null || !i.hasExtra("adn")) return;
        String code = "window.adhanNative&&adhanNative(" + JSONObject.quote(String.valueOf(i.getStringExtra("adn")))
                + "," + JSONObject.quote(String.valueOf(i.getStringExtra("adt"))) + ")";
        i.removeExtra("adn");
        if (pageOk) js(code); else pendAd = code;
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        adhanIntent(i);
        // bouton Accueil de la télécommande : ferme la caméra ou la fenêtre ouverte
        if (i.hasCategory(Intent.CATEGORY_HOME)) js("window.boutonAccueil&&boutonAccueil()");
        ouvrirIntent(i);
    }

    // ouvrir une tuile : am start -n io.github.izakbo.accueil/.MainActivity --es ouvrir cams
    private void ouvrirIntent(Intent i) {
        if (i == null) return;
        String o = i.getStringExtra("ouvrir");
        i.removeExtra("ouvrir");
        if (o == null || !o.matches("[a-z0-9.:]{1,24}")) return;
        final String code = "window.ouvrirTuile&&ouvrirTuile(" + JSONObject.quote(o) + ")";
        if (pageOk && web != null) web.postDelayed(new Runnable() { public void run() { js(code); } }, 300);
        else pendAd = code;
    }

    @Override
    protected void onResume() {
        super.onResume();
        devant = true;
        js("window.onAppsChanged&&onAppsChanged()");
        js("window.onVis&&onVis(true)");      // reprend la caméra et l'écran de veille
    }

    @Override
    protected void onPause() {
        devant = false;
        // une autre appli passe devant : la page coupe la caméra (mémoire / réseau) et n'allume pas l'écran de veille derrière
        js("window.onVis&&onVis(false)");
        super.onPause();
    }

    /** l'accueil est à l'écran : les flèches du téléphone sont traitées ici, tout de suite (sans Home Assistant ni adb) */
    private volatile boolean devant = false;

    private boolean navLocale(String t) {
        if (!devant || !pageOk) return false;
        String k = t.equals("up") ? "ArrowUp" : t.equals("down") ? "ArrowDown" : t.equals("left") ? "ArrowLeft"
                : t.equals("right") ? "ArrowRight" : t.equals("ok") ? "Enter" : t.equals("back") ? "Escape"
                : t.equals("menu") ? "ContextMenu" : null;
        if (k == null) return false;
        key(k);
        return true;
    }

    @Override
    protected void onDestroy() {
        if (ici == this) ici = null;
        try { unregisterReceiver(appsReceiver); } catch (Exception ignored) { }
        try { unregisterReceiver(etatReceiver); } catch (Exception ignored) { }
        try { if (srv != null) srv.close(); } catch (Exception ignored) { }
        super.onDestroy();
    }

    private void js(final String code) {
        if (web == null) return;
        web.post(new Runnable() {
            public void run() { web.evaluateJavascript(code, null); }
        });
    }

    private void key(String name) {
        js("dispatchEvent(new KeyboardEvent('keydown',{key:'" + name + "'}));"
                + "dispatchEvent(new KeyboardEvent('keyup',{key:'" + name + "'}))");
    }

    /** Retour = fermer (Échap dans la page) ; Menu ≡ = options de l'appli. On ne quitte jamais le launcher. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0)   // chronomètre (retard des lampes)
            android.util.Log.i("ChronoAcc", "touche " + k + " retard " + (android.os.SystemClock.uptimeMillis() - e.getEventTime()) + " ms");
        if (k == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) key("Escape");
            return true;
        }
        if (k == KeyEvent.KEYCODE_MENU) {
            if (e.getAction() == KeyEvent.ACTION_UP) key("ContextMenu");
            return true;
        }
        // Bouton micro de la télécommande : ouvre l'assistant vocal choisi sur l'appareil.
        if (k == KeyEvent.KEYCODE_SEARCH || k == KeyEvent.KEYCODE_VOICE_ASSIST) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                try {
                    android.content.Intent a = new android.content.Intent(android.content.Intent.ACTION_ASSIST);
                    a.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                    String c = android.provider.Settings.Secure.getString(getContentResolver(), "assistant");
                    android.content.ComponentName cn = (c == null || c.isEmpty()) ? null : android.content.ComponentName.unflattenFromString(c);
                    if (cn != null) a.setComponent(cn);   // l'assistant choisi, sans écran de choix
                    startActivity(a);
                } catch (Exception ignored) { }
            }
            return true;
        }
        // appui long sur OK : minuterie ici (certaines télécommandes n'envoient pas de répétition)
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (e.getRepeatCount() > 0) return true;          // les répétitions ne vont pas à la page
                if (web != null) { web.removeCallbacks(okLong); web.postDelayed(okLong, 650); }
            } else if (e.getAction() == KeyEvent.ACTION_UP && web != null) {
                web.removeCallbacks(okLong);
            }
        }
        return super.dispatchKeyEvent(e);
    }

    private final Runnable okLong = new Runnable() {
        @Override public void run() { js("window.okLong&&okLong()"); }
    };

    @Override
    public void onBackPressed() { /* le launcher reste ouvert */ }

    // ---------- téléphone -> télé : petit serveur local (port 8088), protégé par une clé dans le QR code ----------
    private static final int PORT = 8088;
    private static final int MAX_CORPS = 8 * 1024 * 1024;
    /** Box de la chambre d'amis (pas une Fire TV « AFT… ») : ses boutons visent la chambre d'amis, jamais la première télé. */
    static final boolean GUEST = !android.os.Build.MODEL.startsWith("AFT");

    /** Lampes de la chambre d'amis, dans l'ordre des tuiles du téléphone (assets/guest-lampes.html). */
    static final String[] GUEST_LAMPES = {"light.guest_room", "light.guest_lamps",
            "light.guest_lamp", "light.guest_lamp_2", "light.guest_lamp_3", "light.guest_floor_lamp"};

    private String pageTel() throws Exception {
        String h = new String(lireAsset("assets/telephone.html"), "UTF-8").replace("__K__", cle);
        if (GUEST) h = h.replace("<div class=\"sec\">TÉLÉ ET LAMPES</div>", "<div class=\"sec\">CHAMBRE D'AMIS</div>")
                .replace("'Télé et lampes allumées'", "'Chambre allumée'").replace("'Télé et lampes éteintes'", "'Chambre éteinte'")
                .replace("<div class=\"sec\">SCÈNES</div>", new String(lireAsset("assets/guest-lampes.html"), "UTF-8"))
                .replace("<div class=\"chips\"><button class=\"chip\" onclick=\"cmd('/scene','gaming'", "<div class=\"chips\" style=\"display:none\"><button class=\"chip\" onclick=\"cmd('/scene','gaming'");
        return h;
    }
    private ServerSocket srv;
    private String cle;

    private File dossierPhotos() {
        File d = new File(getFilesDir(), "photos");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private void demarrerServeur() {
        android.content.SharedPreferences sp = getSharedPreferences("pont", MODE_PRIVATE);
        cle = sp.getString("cle", null);
        if (cle == null) {
            String r = Long.toString(Math.abs(new java.security.SecureRandom().nextLong()), 36);
            cle = r.length() > 8 ? r.substring(0, 8) : r;
            sp.edit().putString("cle", cle).apply();
        }
        new Thread(new Runnable() {
            public void run() {
                try {
                    srv = new ServerSocket(PORT);
                    while (!srv.isClosed()) {
                        final Socket s = srv.accept();
                        new Thread(new Runnable() { public void run() { traiter(s); } }).start();
                    }
                } catch (Exception ignored) { }
            }
        }).start();
    }

    private String ligne(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 4096) break;
        }
        return sb.toString();
    }

    private byte[] lireAsset(String nom) throws Exception {
        InputStream a = getAssets().open(nom);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[4096]; int n;
        while ((n = a.read(buf)) > 0) bo.write(buf, 0, n);
        a.close();
        return bo.toByteArray();
    }

    private void repondre(OutputStream out, int code, String type, byte[] corps) throws Exception {
        String h = "HTTP/1.1 " + code + (code == 200 ? " OK" : " Erreur") + "\r\nContent-Type: " + type
                + "\r\nContent-Length: " + corps.length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
        out.write(h.getBytes("UTF-8"));
        out.write(corps);
        out.flush();
    }

    private void traiter(Socket s) {
        try {
            s.setSoTimeout(10000);
            InputStream in = new java.io.BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            String req = ligne(in);
            String[] p = req.split(" ");
            if (p.length < 2) { s.close(); return; }
            int len = 0;
            String h;
            while ((h = ligne(in)).length() > 0) {
                if (h.toLowerCase().startsWith("content-length:")) {
                    try { len = Integer.parseInt(h.substring(15).trim()); } catch (Exception ignored) { }
                }
            }
            String chemin = p[1], q = "";
            int qi = chemin.indexOf('?');
            if (qi >= 0) { q = chemin.substring(qi + 1); chemin = chemin.substring(0, qi); }
            boolean ok = false;
            for (String kv : q.split("&")) if (kv.equals("k=" + cle)) ok = true;
            if (!ok) { repondre(out, 403, "text/plain; charset=utf-8", "Refusé".getBytes("UTF-8")); s.close(); return; }
            if (len < 0 || len > MAX_CORPS) { repondre(out, 413, "text/plain", "trop gros".getBytes()); s.close(); return; }
            byte[] corps = new byte[len];
            int lu = 0;
            while (lu < len) { int n = in.read(corps, lu, len - lu); if (n < 0) break; lu += n; }
            if (p[0].equals("GET") && chemin.equals("/")) {
                repondre(out, 200, "text/html; charset=utf-8", pageTel().getBytes("UTF-8"));
            } else if (p[0].equals("GET") && chemin.equals("/icon.png")) {
                repondre(out, 200, "image/png", lireAsset("assets/icone.png"));
            } else if (p[0].equals("GET") && chemin.equals("/manifest.json")) {
                String m = "{\"name\":\"Ma t\u00e9l\u00e9\",\"short_name\":\"Ma t\u00e9l\u00e9\",\"start_url\":\"/?k=" + cle
                        + "\",\"scope\":\"/\",\"display\":\"standalone\",\"orientation\":\"portrait\",\"background_color\":\"#000000\",\"theme_color\":\"#000000\","
                        + "\"icons\":[{\"src\":\"/icon.png?k=" + cle + "\",\"sizes\":\"512x512\",\"type\":\"image/png\",\"purpose\":\"any\"}]}";
                repondre(out, 200, "application/manifest+json; charset=utf-8", m.getBytes("UTF-8"));
            } else if (p[0].equals("POST") && chemin.equals("/msg")) {
                String t = new String(corps, "UTF-8").trim();
                if (t.length() > 140) t = t.substring(0, 140);
                js("window.island&&island(" + JSONObject.quote(t) + ")");
                repondre(out, 200, "text/plain", "ok".getBytes());
            } else if (p[0].equals("POST") && chemin.equals("/timer")) {
                int m = Integer.parseInt(new String(corps, "UTF-8").trim());
                if (m < 1 || m > 180) m = 5;
                js("window.islandTimer&&islandTimer(" + m + ")");
                repondre(out, 200, "text/plain", "ok".getBytes());
            } else if (p[0].equals("POST") && chemin.equals("/photo")) {
                File d = dossierPhotos();
                File f = new File(d, "p" + System.currentTimeMillis() + ".jpg");
                FileOutputStream fo = new FileOutputStream(f);
                fo.write(corps);
                fo.close();
                File[] l = d.listFiles();
                if (l != null && l.length > 12) {
                    java.util.Arrays.sort(l);
                    for (int i = 0; i < l.length - 12; i++) l[i].delete();
                }
                js("window.onPhotos&&onPhotos()");
                repondre(out, 200, "text/plain", "ok".getBytes());
            } else if (p[0].equals("POST") && chemin.equals("/adhan")) {
                int dans = 0;
                for (String kv : q.split("&")) if (kv.startsWith("in=")) { try { dans = Integer.parseInt(kv.substring(3)); } catch (Exception ignored) { } }
                if (dans > 0) AdhanReceiver.test(MainActivity.this, dans);   // test : réveil dans N secondes
                else if (q.contains("dua=1")) js("window.adhan&&adhan('Dohr','13:00'); setTimeout(adEnd,3500)");
                else js("window.adhan&&adhan('Fajr','06:18')");
                repondre(out, 200, "text/plain", "ok".getBytes());
            } else if (p[0].equals("POST") && chemin.equals("/clear")) {
                File[] l = dossierPhotos().listFiles();
                if (l != null) for (File f : l) f.delete();
                js("window.onPhotos&&onPhotos(1)");
                repondre(out, 200, "text/plain", "ok".getBytes());
            } else if (p[0].equals("GET") && chemin.equals("/apps")) {
                // télécommande du téléphone : les mêmes applis que le dock
                JSONArray l = new JSONArray(new Pont().apps()), o = new JSONArray();
                for (int i = 0; i < l.length(); i++) {
                    JSONObject a = l.getJSONObject(i);
                    String b = a.optString("b"), ic = a.optString("i"), pk = a.optString("p"), n = a.optString("n");
                    if (a.optBoolean("s") && b.isEmpty()) continue;
                    JSONObject x = new JSONObject();
                    x.put("n", n); x.put("p", pk); x.put("img", b.isEmpty() ? ic : b); x.put("ban", !b.isEmpty());
                    o.put(x);
                }
                repondre(out, 200, "application/json; charset=utf-8", o.toString().getBytes("UTF-8"));
            } else if (p[0].equals("POST") && chemin.equals("/launch")) {
                boolean fait = new Pont().launch(new String(corps, "UTF-8").trim());
                if (fait) js("window.onPhoneLaunch&&onPhoneLaunch(" + JSONObject.quote(new String(corps, "UTF-8").trim()) + ")");
                repondre(out, fait ? 200 : 404, "text/plain", (fait ? "ok" : "non").getBytes());
            } else if (p[0].equals("POST") && chemin.equals("/media")) {
                String t = new String(corps, "UTF-8").trim();
                int kc = t.equals("next") ? KeyEvent.KEYCODE_MEDIA_NEXT : t.equals("prev") ? KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        : t.equals("ff") ? KeyEvent.KEYCODE_MEDIA_FAST_FORWARD : t.equals("rw") ? KeyEvent.KEYCODE_MEDIA_REWIND : KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
                android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
                am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, kc));
                am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, kc));
                repondre(out, 200, "text/plain", "ok".getBytes());
            } else if (p[0].equals("POST") && chemin.equals("/home")) {
                auPremierPlan(MainActivity.this);
                repondre(out, 200, "text/plain", "ok".getBytes());
            } else if (p[0].equals("POST") && chemin.equals("/wifiqr")) {
                // QR du Wi-Fi invités affiché sur la télé depuis la télécommande iPhone
                String pw = new String(corps, "UTF-8").trim();
                if (pw.length() > 120) pw = pw.substring(0, 120); // "nom\nmot de passe" possible
                final String code = "wifiPhone(" + org.json.JSONObject.quote(pw) + ")";
                final boolean dejaDevant = devant;
                if (!dejaDevant) auPremierPlan(MainActivity.this);   // déjà à l'écran : on ne relance pas (l'écran clignotait)
                final String[] res = {"err"};
                final java.util.concurrent.CountDownLatch fin = new java.util.concurrent.CountDownLatch(1);
                if (web != null) web.postDelayed(new Runnable() { public void run() {
                    web.evaluateJavascript(code, new android.webkit.ValueCallback<String>() {
                        public void onReceiveValue(String v) {
                            if (v != null && v.contains("ssid")) res[0] = "ssid";
                            else if (v != null && v.contains("pass")) res[0] = "pass";
                            else if (v != null && v.contains("ok")) res[0] = "ok";
                            fin.countDown();
                        }
                    });
                } }, dejaDevant ? 0 : 600);
                try { fin.await(4, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                repondre(out, 200, "text/plain", res[0].getBytes());
            } else if (p[0].equals("POST") && chemin.equals("/scene")) {
                String t = new String(corps, "UTF-8").trim();
                if (GUEST && t.matches("g[tbc]:[0-5](:[a-z0-9]{1,8})?")) {   // tuiles des lampes : gt:n (bascule), gb:n:1-100, gc:n:couleur
                    String[] g = t.split(":");
                    String id = GUEST_LAMPES[Integer.parseInt(g[1])];
                    if (g[0].equals("gt") && g.length == 2) haWeb("a=toggle&id=" + id);
                    else if (g[0].equals("gb") && g.length == 3 && g[2].matches("\\d{1,3}")) haWeb("a=guestbri&id=" + id + "&v=" + g[2]);
                    else if (g[0].equals("gc") && g.length == 3) haWeb("a=guestcol&id=" + id + "&c=" + g[2]);
                }
                if (!GUEST && (t.equals("gaming") || t.equals("cinema"))) js("relais('/scene?n=" + t + "').catch(function(){})");
                repondre(out, 200, "text/plain", "ok".getBytes());
            } else if (p[0].equals("POST") && (chemin.equals("/vol") || chemin.equals("/nav") || chemin.equals("/off") || chemin.equals("/on"))) {
                // volume de la télé (Home Assistant) et flèches (adb) : passent par le relais du PC
                String t = new String(corps, "UTF-8").trim();
                if (!t.matches("[a-z]{1,6}")) t = "x";
                // sans PC : directement Home Assistant (+ réveil de la télé par la clé)
                if (chemin.equals("/nav") && (navLocale(t) || (t.equals("home") && devant))) {
                    repondre(out, 200, "application/json", "{\"ok\":true}".getBytes());
                    s.close();
                    return;
                }
                if (GUEST && chemin.equals("/nav")) { // autre appli devant : la box se pilote elle-même (ADB local), sans PC
                    int kc = t.equals("up") ? 19 : t.equals("down") ? 20 : t.equals("left") ? 21 : t.equals("right") ? 22
                            : t.equals("ok") ? 23 : t.equals("back") ? 4 : t.equals("home") ? 3 : t.equals("menu") ? 82 : 0;
                    String r = kc == 0 ? "err" : AdbLocal.touche(kc);
                    repondre(out, r.equals("ok") ? 200 : 502, "application/json", ("{\"ok\":" + r.equals("ok") + ",\"w\":\"" + r + "\"}").getBytes());
                    s.close();
                    return;
                }
                if (GUEST && chemin.equals("/vol")) { // pas de télé pilotée ici : volume de la box elle-même
                    android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                    int st = android.media.AudioManager.STREAM_MUSIC;
                    if (t.equals("mute")) am.adjustStreamVolume(st, android.media.AudioManager.ADJUST_TOGGLE_MUTE, 0);
                    else am.adjustStreamVolume(st, t.equals("up") ? android.media.AudioManager.ADJUST_RAISE : android.media.AudioManager.ADJUST_LOWER, 0);
                    boolean mu = android.os.Build.VERSION.SDK_INT >= 23 && am.isStreamMute(st);
                    repondre(out, 200, "application/json", ("{\"ok\":true,\"v\":" + am.getStreamVolume(st) + ",\"m\":" + mu + "}").getBytes());
                    s.close();
                    return;
                }
                if (chemin.equals("/on")) reveilTele();   // chaque box réveille sa propre télé
                String hq = chemin.equals("/off") ? (GUEST ? "a=guestoff" : "a=toutoff") : chemin.equals("/on") ? (GUEST ? "a=guestallume" : "a=toutallume") : chemin.equals("/nav") ? "a=nav&k=" + t : "a=vol&d=" + t;
                long avant = System.currentTimeMillis();
                boolean hok = haWebSync(hq);
                String vj = "";
                if (hok && chemin.equals("/vol")) {   // attend la nouvelle valeur envoyée par Home Assistant (2,5 s max)
                    synchronized (volVerrou) {
                        long fin = avant + 2500;
                        while (volQuand < avant && System.currentTimeMillis() < fin) {
                            try { volVerrou.wait(Math.max(1, fin - System.currentTimeMillis())); } catch (InterruptedException ignored) { break; }
                        }
                        if (volTele >= 0) vj = ",\"v\":" + volTele + ",\"m\":" + volMuet;
                    }
                }
                repondre(out, hok ? 200 : 502, "application/json", ("{\"ok\":" + hok + vj + "}").getBytes());
            } else if (p[0].equals("POST") && chemin.equals("/dodo")) {
                int m = 0;
                try { m = Integer.parseInt(new String(corps, "UTF-8").trim()); } catch (Exception ignored) { }
                if (m < 0 || m > 240) m = 0;
                DodoReceiver.regler(MainActivity.this, m);
                js("try{drawSet()}catch(e){}; window.island&&island(" + JSONObject.quote(m > 0 ? "Arrêt dans " + m + " min" : "Minuteur annulé") + ",3000,'t')");
                repondre(out, 200, "text/plain", "ok".getBytes());
            } else {
                repondre(out, 404, "text/plain", "non".getBytes());
            }
            s.close();
        } catch (Exception e) {
            try { s.close(); } catch (Exception ignored) { }
        }
    }
    /** image de l'appli dans sa plus haute densité disponible (sinon null) */
    private Drawable haute(PackageManager pm, ActivityInfo ai, int id) {
        if (id == 0) return null;
        try {
            android.content.res.Resources r = pm.getResourcesForApplication(ai.applicationInfo);
            return r.getDrawableForDensity(id, android.util.DisplayMetrics.DENSITY_XXXHIGH, null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Couleur du bord gauche de l'image : sert à remplir les côtés quand le logo n'a pas la forme de la tuile. */
    private int couleurBord(Bitmap s) {
        try {
            int px = s.getPixel(1, s.getHeight() / 2);
            return android.graphics.Color.alpha(px) < 40 ? 0xFF1C1C1E : (px | 0xFF000000);
        } catch (Exception e) { return 0xFF1C1C1E; }
    }

    /** Dessine une image entière dans le rectangle (garde ses proportions), sans couper. */
    private void dessineEntier(Canvas c, Drawable d, int w, int h) {
        if (d instanceof android.graphics.drawable.BitmapDrawable && ((android.graphics.drawable.BitmapDrawable) d).getBitmap() != null) {
            Bitmap src = ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
            float r = Math.min((float) w / src.getWidth(), (float) h / src.getHeight());
            float dw = src.getWidth() * r, dh = src.getHeight() * r;
            android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG | android.graphics.Paint.ANTI_ALIAS_FLAG);
            c.drawBitmap(src, null, new android.graphics.RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f), pt);
        } else {
            d.setBounds(0, 0, w, h);
            d.draw(c);
        }
    }

    private String toDataUri(Drawable d, int w, int h) {
        if (d == null) return "";
        try {
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.setDrawFilter(new android.graphics.PaintFlagsDrawFilter(0, android.graphics.Paint.FILTER_BITMAP_FLAG | android.graphics.Paint.ANTI_ALIAS_FLAG));
            if (w != h && d.getClass().getName().equals("android.graphics.drawable.AdaptiveIconDrawable")) {
                // bannière « adaptative » (Android 8+) : Android l'agrandit de 50 % et coupe les bords (logo tronqué).
                // On dessine le fond puis le logo à la taille exacte de la tuile, comme l'écran Google TV.
                Drawable fond = null, logo = null;
                try {
                    fond = (Drawable) d.getClass().getMethod("getBackground").invoke(d);
                    logo = (Drawable) d.getClass().getMethod("getForeground").invoke(d);
                } catch (Exception ignored) { }
                if (fond != null) { fond.setBounds(0, 0, w, h); fond.draw(c); }
                if (logo != null) dessineEntier(c, logo, w, h);
                else { d.setBounds(0, 0, w, h); d.draw(c); }
            } else if (d instanceof android.graphics.drawable.BitmapDrawable && ((android.graphics.drawable.BitmapDrawable) d).getBitmap() != null) {
                // image simple : on la dessine entière (sans la « gravité » du fichier, qui coupait certains logos)
                Bitmap src = ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
                float r = Math.min((float) w / src.getWidth(), (float) h / src.getHeight());
                float ar = (float) src.getWidth() / src.getHeight(), cible = (float) w / h;
                if (Math.abs(ar - cible) / cible < 0.12f) r = Math.max((float) w / src.getWidth(), (float) h / src.getHeight()); // presque même forme : remplit
                float dw = src.getWidth() * r, dh = src.getHeight() * r;
                if (dw < w || dh < h) c.drawColor(couleurBord(src));
                android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG | android.graphics.Paint.ANTI_ALIAS_FLAG);
                c.drawBitmap(src, null, new android.graphics.RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f), pt);
            } else {
                d.setBounds(0, 0, w, h);
                d.draw(c);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
            b.recycle();
            return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    private final Object volVerrou = new Object();
    private volatile int volTele = -1;
    private volatile boolean volMuet = false;
    private volatile long volQuand = 0;

    private final BroadcastReceiver etatReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String id = i.getStringExtra("id"), st = i.getStringExtra("s");
            // volume de la télé envoyé par Home Assistant : s = "23" ou "m23" (muet)
            if ("volume.tv".equals(id) && st != null && st.matches("m?\\d{1,3}")) {
                synchronized (volVerrou) { volMuet = st.startsWith("m"); volTele = Integer.parseInt(st.replace("m", "")); volQuand = System.currentTimeMillis(); volVerrou.notifyAll(); }
                return;
            }
            // tous les états en un seul envoi : --es all "light.x=on,cover.y=open,..." (un seul « am » = rapide pour la Fire TV)
            String all = i.getStringExtra("all");
            if (all != null) {
                StringBuilder sb = new StringBuilder("window.majTout&&majTout({");
                boolean un = false;
                for (String kv : all.split(",")) {
                    int e = kv.indexOf('=');
                    if (e <= 0) continue;
                    String k = kv.substring(0, e).trim(), v = kv.substring(e + 1).trim();
                    if (!k.matches("[a-z_]+\\.[a-z0-9_]+") || !v.matches("[a-z0-9_]{1,20}")) continue;
                    if (un) sb.append(',');
                    sb.append(JSONObject.quote(k)).append(':').append(JSONObject.quote(v)); un = true;
                }
                if (un) js(sb.append("})").toString());
                return;
            }
            if (id != null && st != null && id.matches("[a-z_]+\\.[a-z0-9_]+") && st.matches("[a-z0-9_]{1,20}"))
                js("window.majEtat&&majEtat(" + JSONObject.quote(id) + "," + JSONObject.quote(st) + ")");
        }
    };

    // ===== Home Assistant sans PC =====
    static final String HA_WEBHOOK = "http://IP_HOME_ASSISTANT:8123/api/webhook/ADRESSE_SECRETE_WEBHOOK";
    static final String[] TELE_MAC = {"AA:BB:CC:DD:EE:01", "AA:BB:CC:DD:EE:02"};
    static final String[] TELE_MAC_GUEST = {"AA:BB:CC:DD:EE:03"};   // télé de la deuxième box
    static final String[] TELE_IP = {"BROADCAST_DU_RESEAU", "IP_DE_LA_TELE", "255.255.255.255"};

    static final String CLE_GAMING = "IP_DE_LA_CLE";   // seule cette clé commande la télé et les lampes de la première télé
    static boolean estGaming() {
        try {
            for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces()))
                for (java.net.InetAddress ad : java.util.Collections.list(ni.getInetAddresses()))
                    if (CLE_GAMING.equals(ad.getHostAddress())) return true;
        } catch (Exception ignored) { }
        return false;
    }
    static boolean haWebSync(String q) {
        // autre clé (chambre d'amis) : bascules, état et ses propres lampes (guestallume/guestoff) seulement, jamais la première télé
        if (!q.startsWith("a=toggle") && !q.startsWith("a=etat") && !q.startsWith("a=guest") && !estGaming()) return false;
        try {
            java.net.HttpURLConnection hc = (java.net.HttpURLConnection) new java.net.URL(HA_WEBHOOK + "?" + q).openConnection();
            // connexion neuve à chaque appui : une ancienne connexion gardée ouverte (keep-alive) pouvait être morte,
            // la box attendait alors 8 s avant de réessayer (lampes allumées avec 9 s de retard)
            hc.setRequestMethod("POST"); hc.setDoOutput(true); hc.setFixedLengthStreamingMode(0);
            hc.setRequestProperty("Connection", "close"); hc.setUseCaches(false);
            hc.setConnectTimeout(3000); hc.setReadTimeout(5000);
            long t0 = android.os.SystemClock.uptimeMillis();
            String quoi = q.length() > 40 ? q.substring(0, 40) : q;
            android.util.Log.i("ChronoAcc", "envoi " + quoi);
            hc.getOutputStream().close();
            int c = hc.getResponseCode(); hc.disconnect();
            android.util.Log.i("ChronoAcc", "reponse " + c + " en " + (android.os.SystemClock.uptimeMillis() - t0) + " ms");
            return c == 200;
        } catch (Exception e) { android.util.Log.i("ChronoAcc", "erreur " + e); return false; }
    }
    static void haWeb(final String q) { new Thread(new Runnable() { public void run() { haWebSync(q); } }).start(); }

    static void reveilTele() {
        new Thread(new Runnable() { public void run() {
            for (int fois = 0; fois < 2; fois++) {
                try {
                    java.net.DatagramSocket ds = new java.net.DatagramSocket(); ds.setBroadcast(true);
                    for (String mac : GUEST ? TELE_MAC_GUEST : TELE_MAC) {
                        byte[] m = new byte[6]; String[] h = mac.split(":");
                        for (int k = 0; k < 6; k++) m[k] = (byte) Integer.parseInt(h[k], 16);
                        byte[] p = new byte[102];
                        for (int k = 0; k < 6; k++) p[k] = (byte) 0xff;
                        for (int k = 6; k < 102; k++) p[k] = m[(k - 6) % 6];
                        for (String ip : TELE_IP) for (int port : new int[]{9, 7})
                            ds.send(new java.net.DatagramPacket(p, p.length, java.net.InetAddress.getByName(ip), port));
                    }
                    ds.close();
                    Thread.sleep(1500);
                } catch (Exception ignored) { }
            }
        } }).start();
    }

    private class Pont {

        /** Liste des applis qu'on peut ouvrir : [{n: nom, p: paquet, b: bannière, i: icône}] */
        @JavascriptInterface
        public String apps() {
            PackageManager pm = getPackageManager();
            Map<String, ResolveInfo> vues = new LinkedHashMap<String, ResolveInfo>();
            String[] cats = { Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER };
            for (String cat : cats) {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(cat);
                List<ResolveInfo> l = pm.queryIntentActivities(i, 0);
                for (ResolveInfo r : l) {
                    String p = r.activityInfo.packageName;
                    if (!vues.containsKey(p)) vues.put(p, r);
                }
            }
            JSONArray out = new JSONArray();
            for (Map.Entry<String, ResolveInfo> en : vues.entrySet()) {
                String p = en.getKey();
                if (p.equals(getPackageName())) continue;
                try {
                    ActivityInfo ai = en.getValue().activityInfo;
                    long maj = 0;
                    try {
                        PackageInfo pi = pm.getPackageInfo(p, 0);
                        maj = pi.lastUpdateTime;
                    } catch (Exception ignored) { }
                    String cle = p + "@" + maj;
                    String[] img = imageCache.get(cle);
                    if (img == null) {
                        // la meilleure résolution que l'appli fournit (xxxhdpi), dessinée en double taille : net sur la télé
                        int idBan = ai.banner != 0 ? ai.banner : ai.applicationInfo.banner;
                        Drawable ban = haute(pm, ai, idBan);
                        if (ban == null) ban = ai.loadBanner(pm);
                        if (ban == null) ban = ai.applicationInfo.loadBanner(pm);
                        String b = ban != null ? toDataUri(ban, 640, 360) : "";
                        Drawable ico = b.isEmpty() ? haute(pm, ai, ai.getIconResource()) : null;
                        if (ico == null && b.isEmpty()) ico = ai.loadIcon(pm);
                        String ic = b.isEmpty() ? toDataUri(ico, 384, 384) : "";
                        img = new String[] { b, ic };
                        imageCache.put(cle, img);
                    }
                    JSONObject o = new JSONObject();
                    o.put("n", String.valueOf(en.getValue().loadLabel(pm)));
                    o.put("p", p);
                    o.put("b", img[0]);
                    o.put("i", img[1]);
                    o.put("s", (ai.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0);
                    out.put(o);
                } catch (Exception ignored) { }
            }
            return out.toString();
        }

        /** Empreinte rapide de la liste (paquets + mises à jour) : la page ne redessine que si elle change. */
        @JavascriptInterface
        public String sig() {
            PackageManager pm = getPackageManager();
            StringBuilder sb = new StringBuilder();
            String[] cats = { Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER };
            for (String cat : cats) {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(cat);
                for (ResolveInfo r : pm.queryIntentActivities(i, 0)) {
                    String p = r.activityInfo.packageName;
                    long maj = 0;
                    try { maj = pm.getPackageInfo(p, 0).lastUpdateTime; } catch (Exception ignored) { }
                    sb.append(p).append('@').append(maj).append(';');
                }
            }
            return sb.toString();
        }

        /** Ouvre un écran des Paramètres Fire TV : settings, wifi, sound, apps. */
        @JavascriptInterface
        public boolean settings(String quoi) {
            String a = android.provider.Settings.ACTION_SETTINGS;
            if ("wifi".equals(quoi)) a = android.provider.Settings.ACTION_WIFI_SETTINGS;
            else if ("apps".equals(quoi)) a = android.provider.Settings.ACTION_APPLICATION_SETTINGS;
            try {
                Intent i = new Intent(a);
                // Fire OS 6 : ACTION_SETTINGS renvoie à l'accueil Amazon, on vise les vrais écrans
                if ("settings".equals(quoi) || "sound".equals(quoi))
                    i = new Intent().setClassName("com.amazon.tv.launcher", "com.amazon.tv.launcher.ui.MainSettingsActivity");
                else if ("bt".equals(quoi))
                    i = new Intent().setClassName("com.amazon.tv.settings.v2", "com.amazon.tv.settings.v2.tv.controllers_bluetooth_devices.ControllersAndBluetoothActivity");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return true;
            } catch (Exception e) {
                // écran protégé par Amazon (ex. Son) : on ouvre les Paramètres généraux
                try {
                    Intent g = new Intent(android.provider.Settings.ACTION_SETTINGS);
                    g.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(g);
                    return true;
                } catch (Exception e2) {
                    return false;
                }
            }
        }

        /** Nom du réseau Wi-Fi actuel (ou vide). */
        @JavascriptInterface
        public String wifi() {
            try {
                android.net.wifi.WifiManager w = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                String n = w.getConnectionInfo().getSSID();
                if (n == null || n.contains("unknown")) return "";
                return n.replace("\"", "");
            } catch (Exception e) {
                return "";
            }
        }

        /** Adresse IP de la télé sur le Wi-Fi (pour le QR code téléphone). */
        @JavascriptInterface
        public String ip() {
            try {
                android.net.wifi.WifiManager w = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                int a = w.getConnectionInfo().getIpAddress();
                if (a == 0) return "";
                return (a & 255) + "." + ((a >> 8) & 255) + "." + ((a >> 16) & 255) + "." + ((a >> 24) & 255);
            } catch (Exception e) {
                return "";
            }
        }

        /** Clé secrète du QR code téléphone. */
        @JavascriptInterface
        public String key() { return cle == null ? "" : cle; }

        /** Photos envoyées depuis le téléphone : liste d'adresses file:// */
        @JavascriptInterface
        public String photos() {
            JSONArray a = new JSONArray();
            File[] l = dossierPhotos().listFiles();
            if (l != null) {
                java.util.Arrays.sort(l);
                for (File f : l) a.put("file://" + f.getAbsolutePath());
            }
            return a.toString();
        }

        /** Liste des prochaines prières « epoch|Nom|HH:MM;... » + mode (0 = coupé) : programme les alarmes. */
        @JavascriptInterface
        public void adhanPlan(String mode, String lignes) {
            getSharedPreferences("pont", MODE_PRIVATE).edit().putString("admode", mode).putString("adplan", lignes).apply();
            AdhanReceiver.planifier(MainActivity.this);
        }

        /** Volume de l'adhan : on = volume 9 (on garde l'ancien), off = on remet l'ancien volume. */
        @JavascriptInterface
        public void adVol(boolean on) {
            try {
                android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
                android.content.SharedPreferences sp = getSharedPreferences("pont", MODE_PRIVATE);
                int m = android.media.AudioManager.STREAM_MUSIC;
                if (on) {
                    if (sp.getInt("advol", -1) < 0) sp.edit().putInt("advol", am.getStreamVolume(m)).apply();
                    if (am.isStreamMute(m)) am.adjustStreamVolume(m, android.media.AudioManager.ADJUST_UNMUTE, 0);
                    am.setStreamVolume(m, Math.min(9, am.getStreamMaxVolume(m)), 0);
                } else {
                    int v = sp.getInt("advol", -1);
                    if (v >= 0) { am.setStreamVolume(m, v, 0); sp.edit().remove("advol").apply(); }
                }
            } catch (Exception ignored) { }
        }

        /** Son coupé ? */
        @JavascriptInterface
        public boolean muted() {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
            return am.isStreamMute(android.media.AudioManager.STREAM_MUSIC);
        }

        /** Coupe ou remet le son (affiche le volume Fire TV). Renvoie le nouvel état. */
        @JavascriptInterface
        public boolean toggleMute() {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
            am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_TOGGLE_MUTE, android.media.AudioManager.FLAG_SHOW_UI);
            return am.isStreamMute(android.media.AudioManager.STREAM_MUSIC);
        }

        /** Minuteur de sommeil : minutes (0 = annuler). Renvoie l'heure d'arrêt en ms. */
        @JavascriptInterface
        public String dodo(int minutes) { return String.valueOf(DodoReceiver.regler(MainActivity.this, minutes)); }

        /** Home Assistant sans PC : appelle la règle « Accueil télé (sans PC) » (adresse secrète). */
        @JavascriptInterface
        public void ha(final String q) { haWeb(q); }

        /** Allume la télé par le réseau (Wake-on-LAN), envoyé par la clé elle-même. */
        @JavascriptInterface
        public void wol() { reveilTele(); }

        /** Vrai sur la box de la chambre d'amis. */
        @JavascriptInterface
        public boolean guest() { return GUEST; }

        @JavascriptInterface
        public String dodoFin() { return String.valueOf(getSharedPreferences("pont", MODE_PRIVATE).getLong("dodo", 0)); }

        /** Désinstalle une appli : Android affiche sa fenêtre de confirmation (OK / Annuler). */
        @JavascriptInterface
        public boolean uninstall(String p) {
            if (p == null || !p.matches("[A-Za-z0-9_.]+") || p.equals(getPackageName())) return false;
            try {
                if ((getPackageManager().getApplicationInfo(p, 0).flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) return false;
                Intent i = new Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + p));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        /** Ouvre une appli par son nom de paquet. */
        @JavascriptInterface
        public boolean launch(String p) {
            PackageManager pm = getPackageManager();
            Intent i = pm.getLeanbackLaunchIntentForPackage(p);
            if (i == null) i = pm.getLaunchIntentForPackage(p);
            if (i == null && "com.amazon.venezia".equals(p)) {
                // Amazon Appstore : pas toujours d'icône de lancement, on l'ouvre par son lien
                i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("amzn://apps/android?s="));
            }
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(i);
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }
}
