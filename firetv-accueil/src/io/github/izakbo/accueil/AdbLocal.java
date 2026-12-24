package io.github.izakbo.accueil;

import android.content.Context;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;

/**
 * La box Guest se pilote elle-même : petit client ADB vers son propre débogage réseau
 * (127.0.0.1:5555), pour envoyer flèches / OK / Retour même quand une autre appli est devant.
 * La première fois, la télé demande « Autoriser le débogage ? » : on accepte une seule fois.
 */
final class AdbLocal {
    private static final int PORT = 5555;   // port du débogage réseau de la box (à changer si le vôtre est différent)
    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
            OKAY = 0x59414b4f, CLSE = 0x45534c43, WRTE = 0x45545257;

    private static Context ctx;
    private static Socket sock;
    private static DataInputStream in;
    private static OutputStream out;
    private static KeyPair kp;
    private static int ids = 1;
    /** "ok", "auth" (en attente de l'accord sur la télé) ou "err". */
    static volatile String etat = "err";
    private static volatile boolean enCours = false;

    static void init(Context c) { ctx = c.getApplicationContext(); }

    /** Ouvre la connexion en arrière-plan (fait apparaître la demande d'accord tout de suite). */
    static void preparer() {
        new Thread(new Runnable() { public void run() { synchronized (AdbLocal.class) { try { connecter(60000); } catch (Exception e) { fermer(); } } } }).start();
    }

    /** Envoie une touche Android (keycode). Renvoie "ok", "auth" ou "err". */
    static String touche(int keycode) {
        if (enCours) return "auth".equals(etat) ? "auth" : "err";   // demande d'accord affichée sur la télé
        synchronized (AdbLocal.class) {
            for (int essai = 0; essai < 2; essai++) {
                try {
                    if (sock == null) connecter(4000);
                    shell("input keyevent " + keycode);
                    etat = "ok";
                    return "ok";
                } catch (Exception e) {
                    fermer();
                    if ("auth".equals(etat)) { preparer(); return "auth"; }
                }
            }
            return "err";
        }
    }

    // ---------- protocole ADB ----------

    private static void connecter(int attenteAccord) throws Exception {
        if (sock != null) return;
        if (enCours) throw new Exception("occupé");
        enCours = true;
        try {
            Socket s = new Socket();
            s.connect(new InetSocketAddress("127.0.0.1", PORT), 2000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(5000);
            sock = s; in = new DataInputStream(s.getInputStream()); out = s.getOutputStream();
            envoyer(CNXN, 0x01000000, 256 * 1024, "host::\0".getBytes("UTF-8"));
            boolean signe = false, clef = false;
            while (true) {
                int[] h = new int[6];
                byte[] d = lire(h);
                if (h[0] == CNXN) { etat = "ok"; sock.setSoTimeout(8000); return; }
                if (h[0] != AUTH || h[1] != 1) throw new Exception("réponse inattendue");
                KeyPair k = cle();
                if (!signe) { signe = true; envoyer(AUTH, 2, 0, signer(k.getPrivate(), d)); }
                else if (!clef) {
                    clef = true; etat = "auth";
                    envoyer(AUTH, 3, 0, clePublique((RSAPublicKey) k.getPublic()));
                    sock.setSoTimeout(attenteAccord);   // la personne accepte sur la télé
                } else throw new Exception("refusé");
            }
        } catch (Exception e) {
            fermer();
            throw e;
        } finally { enCours = false; }
    }

    private static void shell(String cmd) throws Exception {
        int local = ids++;
        envoyer(OPEN, local, 0, ("shell:" + cmd + "\0").getBytes("UTF-8"));
        int distant = 0;
        long fin = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < fin) {
            int[] h = new int[6];
            lire(h);
            if (h[2] != local) continue;
            if (h[0] == OKAY) distant = h[1];
            else if (h[0] == WRTE) envoyer(OKAY, local, h[1], new byte[0]);
            else if (h[0] == CLSE) { envoyer(CLSE, local, h[1], new byte[0]); return; }
        }
        if (distant == 0) throw new Exception("pas de réponse");
    }

    private static void envoyer(int cmd, int a0, int a1, byte[] d) throws Exception {
        int sum = 0;
        for (byte b : d) sum += (b & 0xff);
        byte[] m = new byte[24 + d.length];
        int[] v = {cmd, a0, a1, d.length, sum, cmd ^ 0xffffffff};
        for (int i = 0; i < 6; i++) for (int j = 0; j < 4; j++) m[i * 4 + j] = (byte) (v[i] >>> (8 * j));
        System.arraycopy(d, 0, m, 24, d.length);
        out.write(m);
        out.flush();
    }

    private static byte[] lire(int[] h) throws Exception {
        byte[] b = new byte[24];
        in.readFully(b);
        for (int i = 0; i < 6; i++)
            h[i] = (b[i * 4] & 0xff) | (b[i * 4 + 1] & 0xff) << 8 | (b[i * 4 + 2] & 0xff) << 16 | (b[i * 4 + 3] & 0xff) << 24;
        if (h[3] < 0 || h[3] > 1024 * 1024) throw new Exception("taille");
        byte[] d = new byte[h[3]];
        in.readFully(d);
        return d;
    }

    private static void fermer() {
        try { if (sock != null) sock.close(); } catch (Exception ignored) { }
        sock = null; in = null; out = null;
    }

    // ---------- clé RSA de la box (gardée dans ses fichiers privés) ----------

    private static KeyPair cle() throws Exception {
        if (kp != null) return kp;
        File fPriv = new File(ctx.getFilesDir(), "adb_cle"), fPub = new File(ctx.getFilesDir(), "adb_cle.pub");
        KeyFactory kf = KeyFactory.getInstance("RSA");
        if (fPriv.exists() && fPub.exists()) {
            kp = new KeyPair(kf.generatePublic(new X509EncodedKeySpec(lireFichier(fPub))),
                    kf.generatePrivate(new PKCS8EncodedKeySpec(lireFichier(fPriv))));
        } else {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            kp = g.generateKeyPair();
            ecrire(fPriv, kp.getPrivate().getEncoded());
            ecrire(fPub, kp.getPublic().getEncoded());
        }
        return kp;
    }

    private static final byte[] SHA1_INFO = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    /** Signature PKCS#1 v1.5 du jeton (adbd le traite comme une empreinte SHA-1). */
    private static byte[] signer(PrivateKey k, byte[] jeton) throws Exception {
        byte[] bloc = new byte[256];
        int t = SHA1_INFO.length + jeton.length;
        bloc[0] = 0; bloc[1] = 1;
        for (int i = 2; i < 256 - t - 1; i++) bloc[i] = (byte) 0xff;
        bloc[256 - t - 1] = 0;
        System.arraycopy(SHA1_INFO, 0, bloc, 256 - t, SHA1_INFO.length);
        System.arraycopy(jeton, 0, bloc, 256 - jeton.length, jeton.length);
        Cipher c = Cipher.getInstance("RSA/ECB/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, k);
        return c.doFinal(bloc);
    }

    /** Clé publique au format d'adb (base64 de la structure RSAPublicKey d'Android). */
    private static byte[] clePublique(RSAPublicKey pub) throws Exception {
        final int MOTS = 64;
        BigInteger n = pub.getModulus();
        BigInteger r32 = BigInteger.ZERO.setBit(32);
        BigInteger n0inv = n.remainder(r32).modInverse(r32).negate().mod(r32);
        BigInteger rr = BigInteger.ZERO.setBit(MOTS * 32).modPow(BigInteger.valueOf(2), n);
        byte[] s = new byte[4 + 4 + MOTS * 4 + MOTS * 4 + 4];
        int p = 0;
        p = mot(s, p, MOTS);
        p = mot(s, p, n0inv.intValue());
        for (int i = 0; i < MOTS; i++) p = mot(s, p, n.shiftRight(32 * i).remainder(r32).intValue());
        for (int i = 0; i < MOTS; i++) p = mot(s, p, rr.shiftRight(32 * i).remainder(r32).intValue());
        mot(s, p, pub.getPublicExponent().intValue());
        String txt = android.util.Base64.encodeToString(s, android.util.Base64.NO_WRAP) + " accueil@box\0";
        return txt.getBytes("UTF-8");
    }

    private static int mot(byte[] b, int p, int v) {
        for (int j = 0; j < 4; j++) b[p + j] = (byte) (v >>> (8 * j));
        return p + 4;
    }

    private static byte[] lireFichier(File f) throws Exception {
        byte[] b = new byte[(int) f.length()];
        InputStream i = new FileInputStream(f);
        try { new DataInputStream(i).readFully(b); } finally { i.close(); }
        return b;
    }

    private static void ecrire(File f, byte[] b) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(b); } finally { o.close(); }
    }
}
