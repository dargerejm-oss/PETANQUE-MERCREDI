package com.jmdargere.petanque;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.util.Base64;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.text.Normalizer;
import java.util.Arrays;

/**
 * Lit les notifications de LINE, mais NE GARDE QUE celles du groupe petanque
 * (nom du groupe reglable). Tout reste sur le telephone.
 */
public class LineListener extends NotificationListenerService {

    static final String PREFS = "line";
    static final String LINE_PKG = "jp.naver.line.android";

    static String norm(String s) {
        if (s == null) {
            return "";
        }
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase();
    }

    /** Diagnostic : Android a connecte l'ecouteur (sans contenu de message) */
    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        try {
            SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            stat(sp, "conn");
            sp.edit().putString("st_t_conn", new java.util.Date().toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** Diagnostic : Android a deconnecte l'ecouteur (sans contenu de message) */
    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        try {
            SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            stat(sp, "deco");
            sp.edit().putString("st_t_deco", new java.util.Date().toString()).apply();
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (!LINE_PKG.equals(sbn.getPackageName())) {
                return;
            }
            Bundle e = sbn.getNotification().extras;
            String ti = str(e.getCharSequence(Notification.EXTRA_TITLE));
            String sub = str(e.getCharSequence(Notification.EXTRA_SUB_TEXT));
            String conv = str(e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
            String tx = str(e.getCharSequence(Notification.EXTRA_BIG_TEXT));
            if (tx.isEmpty()) {
                tx = str(e.getCharSequence(Notification.EXTRA_TEXT));
            }
            SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            stat(sp, "vu");
            if (tx.isEmpty()) {
                stat(sp, "sans_texte");
                sample(sp, "sans texte : " + ti + " | " + sub + " | " + conv);
                return;
            }
            String grp = norm(sp.getString("grp", "petanque"));
            String all = norm(ti + " " + sub + " " + conv);
            if (!grp.isEmpty() && !all.contains(grp)) {
                stat(sp, "autre_groupe"); // autre conversation : on ignore et on ne garde rien
                sample(sp, "autre groupe : " + ti + " | " + sub + " | " + conv);
                return;
            }
            stat(sp, "garde");
            try {
                saveAvatars(sbn, e, tx, sp);
            } catch (Throwable ignored) {
            }
            JSONArray q = new JSONArray(sp.getString("q", "[]"));
            long now = System.currentTimeMillis();
            if (q.length() > 0) {
                JSONObject last = q.getJSONObject(q.length() - 1);
                if (last.optString("ti").equals(ti) && last.optString("tx").equals(tx)
                        && now - last.optLong("t") < 5000) {
                    return;
                }
            }
            JSONObject o = new JSONObject();
            o.put("t", now);
            o.put("ti", ti);
            o.put("tx", tx);
            q.put(o);
            JSONArray out = new JSONArray();
            for (int i = Math.max(0, q.length() - 600); i < q.length(); i++) {
                out.put(q.get(i));
            }
            sp.edit().putString("q", out.toString()).apply();
            notifierLine(sp, out);
        } catch (Exception ignored) {
        }
    }

    /** Fenêtre de la semaine en cours : lundi 6 h jusqu'au mercredi 16 h (même règle que l'appli). */
    static long[] fenetre() {
        java.util.Calendar n = java.util.Calendar.getInstance();
        int dow = n.get(java.util.Calendar.DAY_OF_WEEK);
        int add = ((java.util.Calendar.WEDNESDAY - dow) + 7) % 7;
        java.util.Calendar b = (java.util.Calendar) n.clone();
        b.add(java.util.Calendar.DAY_OF_MONTH, add);
        b.set(java.util.Calendar.HOUR_OF_DAY, 16);
        b.set(java.util.Calendar.MINUTE, 0);
        b.set(java.util.Calendar.SECOND, 0);
        b.set(java.util.Calendar.MILLISECOND, 0);
        if (b.getTimeInMillis() <= n.getTimeInMillis()) {
            b.add(java.util.Calendar.DAY_OF_MONTH, 7);
        }
        java.util.Calendar a = (java.util.Calendar) b.clone();
        a.add(java.util.Calendar.DAY_OF_MONTH, -2);
        a.set(java.util.Calendar.HOUR_OF_DAY, 6);
        return new long[]{a.getTimeInMillis(), b.getTimeInMillis()};
    }

    /** Notification à chaque message LINE gardé : nombre de messages de la semaine. Ne modifie aucune inscription. */
    private void notifierLine(SharedPreferences sp, JSONArray q) {
        try {
            long[] w = fenetre();
            int n = 0;
            for (int i = 0; i < q.length(); i++) {
                long t = q.getJSONObject(i).optLong("t", 0);
                if (t >= w[0] && t <= w[1]) {
                    n++;
                }
            }
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                android.app.NotificationChannel ch = new android.app.NotificationChannel("line", "Messages LINE pétanque", android.app.NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(ch);
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, "line")
                    : new Notification.Builder(this);
            b.setSmallIcon(getApplicationInfo().icon)
                    .setContentTitle("Pétanque : nouveau message LINE")
                    .setContentText("Messages reçus cette semaine : " + n)
                    .setAutoCancel(true);
            nm.notify(4711, b.build());
        } catch (Exception ignored) {
        }
    }

    /** Compteur de diagnostic (aucun contenu de message) */
    static void stat(SharedPreferences sp, String k) {
        SharedPreferences.Editor ed = sp.edit();
        ed.putInt("st_" + k, sp.getInt("st_" + k, 0) + 1).apply();
    }

    /** Dernier exemple d'en-tete de notification ecarte, pour comprendre pourquoi */
    static void sample(SharedPreferences sp, String txt) {
        String t = txt.length() > 160 ? txt.substring(0, 160) : txt;
        sp.edit().putString("st_dernier", t).apply();
    }

    /**
     * Garde la petite photo LINE de chaque personne qui ecrit dans le groupe
     * (photo de la notification). Tout reste sur le telephone.
     */
    private void saveAvatars(StatusBarNotification sbn, Bundle e, String tx, SharedPreferences sp) throws Exception {
        JSONObject av = new JSONObject(sp.getString("av", "{}"));
        boolean changed = false;
        boolean done = false;
        if (Build.VERSION.SDK_INT >= 28) {
            Parcelable[] ms = e.getParcelableArray("android.messages");
            if (ms != null) {
                for (Parcelable m : ms) {
                    if (!(m instanceof Bundle)) {
                        continue;
                    }
                    Bundle b = (Bundle) m;
                    Parcelable pp = b.getParcelable("sender_person");
                    CharSequence nm = b.getCharSequence("sender");
                    if (pp instanceof android.app.Person) {
                        android.app.Person per = (android.app.Person) pp;
                        if (nm == null) {
                            nm = per.getName();
                        }
                        Icon ic = per.getIcon();
                        if (ic != null && nm != null && putAvatar(av, nm.toString(), ic)) {
                            changed = true;
                            done = true;
                        }
                    }
                }
            }
        }
        if (!done) {
            Icon big = sbn.getNotification().getLargeIcon();
            int i = tx.indexOf(": ");
            if (big != null && i > 0 && i < 40) {
                if (putAvatar(av, tx.substring(0, i), big)) {
                    changed = true;
                }
            }
        }
        if (changed) {
            while (av.length() > 150) {
                String oldest = null;
                long ot = Long.MAX_VALUE;
                java.util.Iterator<String> it = av.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    long t = av.getJSONObject(k).optLong("t");
                    if (t < ot) {
                        ot = t;
                        oldest = k;
                    }
                }
                if (oldest == null) {
                    break;
                }
                av.remove(oldest);
            }
            sp.edit().putString("av", av.toString()).apply();
        }
    }

    private boolean putAvatar(JSONObject av, String name, Icon ic) {
        try {
            name = name.trim();
            if (name.isEmpty()) {
                return false;
            }
            Drawable d = ic.loadDrawable(this);
            if (d == null) {
                return false;
            }
            Bitmap bm = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            c.drawColor(Color.WHITE);
            d.setBounds(0, 0, 80, 80);
            d.draw(c);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.JPEG, 78, bo);
            byte[] by = bo.toByteArray();
            JSONObject o = new JSONObject();
            o.put("h", Arrays.hashCode(by));
            o.put("b", Base64.encodeToString(by, Base64.NO_WRAP));
            o.put("t", System.currentTimeMillis());
            av.put(name, o);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String str(CharSequence c) {
        return c == null ? "" : c.toString();
    }
}
