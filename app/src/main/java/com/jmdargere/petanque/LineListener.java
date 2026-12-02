package com.jmdargere.petanque;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Normalizer;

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
            if (tx.isEmpty()) {
                return;
            }
            SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String grp = norm(sp.getString("grp", "petanque"));
            String all = norm(ti + " " + sub + " " + conv);
            if (!grp.isEmpty() && !all.contains(grp)) {
                return; // autre conversation : on ignore et on ne garde rien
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
        } catch (Exception ignored) {
        }
    }

    private static String str(CharSequence c) {
        return c == null ? "" : c.toString();
    }
}
