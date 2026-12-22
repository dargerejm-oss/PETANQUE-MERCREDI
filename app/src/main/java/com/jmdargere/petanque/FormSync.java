package com.jmdargere.petanque;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Lecture de la feuille des inscriptions en arriere-plan (Android).
 * Fenetre : lundi 8 h -> mercredi 16 h. Seules les reponses de la semaine sont prises.
 * Si l'appli est ouverte, c'est elle qui fait la lecture (pour eviter d'ecraser ce qu'on voit).
 */
public class FormSync {

    static volatile boolean foreground = false;
    static final String ACTION = "com.jmdargere.petanque.SYNC";
    static final String STATE = "petanque-mercredi-v3";
    static final String URL_KEY = "formCsvUrl";
    static final String PREFS = "formsync";
    static final long EVERY = 2L * 3600L * 1000L; // toutes les 2 heures

    static File kvFile(Context c, String key) {
        File d = new File(c.getFilesDir(), "kv");
        if (!d.exists()) d.mkdirs();
        return new File(d, key.replaceAll("[^A-Za-z0-9_-]", "_") + ".json");
    }

    static String read(File f) throws Exception {
        if (!f.exists()) return "";
        InputStream in = new FileInputStream(f);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toString("UTF-8");
    }

    static void write(File f, String s) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        o.write(s.getBytes("UTF-8"));
        o.close();
    }

    static PendingIntent pending(Context c) {
        Intent i = new Intent(c, AlarmReceiver.class);
        i.setAction(ACTION);
        return PendingIntent.getBroadcast(c, 3, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Programme la lecture repetee (appele au demarrage de l'appli et au redemarrage du telephone). */
    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 60_000L, EVERY, pending(c));
    }

    /** Lundi 8 h de la semaine en cours. */
    static Calendar windowStart(Calendar now) {
        Calendar s = (Calendar) now.clone();
        int diff = (s.get(Calendar.DAY_OF_WEEK) + 5) % 7; // lundi = 0
        s.add(Calendar.DAY_OF_MONTH, -diff);
        s.set(Calendar.HOUR_OF_DAY, 8);
        s.set(Calendar.MINUTE, 0);
        s.set(Calendar.SECOND, 0);
        s.set(Calendar.MILLISECOND, 0);
        return s;
    }

    static boolean windowOpen(Calendar now) {
        long st = windowStart(now).getTimeInMillis();
        long t = now.getTimeInMillis();
        return t >= st && t <= st + (2L * 24 + 8) * 3600_000L;
    }

    static void run(Context c) {
        try {
            if (foreground) return;
            String url = read(kvFile(c, URL_KEY)).trim();
            if (url.isEmpty()) return;
            Calendar now = Calendar.getInstance();
            if (!windowOpen(now)) return;
            String csv = download(url);
            merge(c, csv, windowStart(now).getTimeInMillis());
        } catch (Exception ignored) {
        }
    }

    /** Lecture immediate, demandee par le bouton « Lire la feuille maintenant » (sans navigateur). */
    static void runNow(Context c, String url) throws Exception {
        String csv = download(url);
        merge(c, csv, windowStart(Calendar.getInstance()).getTimeInMillis());
    }

    static String download(String u) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(u).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(15000);
        InputStream in = con.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        con.disconnect();
        return bo.toString("UTF-8");
    }

    /** Analyse CSV (guillemets acceptes). */
    static List<List<String>> parseCsv(String t) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (q) {
                if (c == '"') {
                    if (i + 1 < t.length() && t.charAt(i + 1) == '"') { f.append('"'); i++; }
                    else q = false;
                } else f.append(c);
            } else if (c == '"') q = true;
            else if (c == ',') { row.add(f.toString()); f.setLength(0); }
            else if (c == '\n') { row.add(f.toString()); rows.add(row); row = new ArrayList<>(); f.setLength(0); }
            else if (c != '\r') f.append(c);
        }
        if (f.length() > 0 || !row.isEmpty()) { row.add(f.toString()); rows.add(row); }
        List<List<String>> out = new ArrayList<>();
        for (List<String> r : rows) {
            boolean any = false;
            for (String x : r) if (!x.trim().isEmpty()) any = true;
            if (any) out.add(r);
        }
        return out;
    }

    static String nrm(String x) {
        String s = Normalizer.normalize(x == null ? "" : x.toLowerCase(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replaceAll("[^a-z0-9 \\-]", " ")
                .replaceAll("\\s+", " ").trim();
        return s;
    }

    static boolean yes(String x) {
        return (x == null ? "" : x.trim()).matches("(?i)oui|o|x|1|true|vrai|yes|y|✔|✓");
    }

    static Calendar parseDate(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(\\d{2})/(\\d{2})/(\\d{4})\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?")
                .matcher(s == null ? "" : s.trim());
        if (!m.find()) return null;
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)) - 1, Integer.parseInt(m.group(1)),
                Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)),
                m.group(6) == null ? 0 : Integer.parseInt(m.group(6)));
        return c;
    }

    static void merge(Context c, String csv, long since) throws Exception {
        List<List<String>> rows = parseCsv(csv);
        if (rows.isEmpty()) return;
        // colonnes : par titre si la ligne de titres est reconnue, sinon par position
        int nom = 0, tir = 1, fem = 2, num = 3, autre = 4, ts = -1, forf = -1, pres = -1;
        List<String> head = rows.get(0);
        boolean hasHead = false;
        for (String h : head) {
            String l = h.toLowerCase();
            if (l.contains("tireur") || l.contains("femme") || l.contains("adh") || l.contains("numéro")
                    || l.contains("numero") || l.contains("horodat")) hasHead = true;
        }
        if (!head.isEmpty() && head.get(0).trim().toLowerCase().startsWith("nom")) hasHead = true;
        if (hasHead) {
            nom = find(head, "nom", "autre|adresse|horodat", 0);
            tir = find(head, "tireur", null, -1);
            fem = find(head, "femme", null, -1);
            num = find(head, "adh|num", null, -1);
            autre = find(head, "autre", null, -1);
            ts = find(head, "horodat", null, -1);
            forf = find(head, "forfait", null, -1);
            pres = find(head, "présence|presence", null, -1);
            rows = rows.subList(1, rows.size());
        }

        File sf = kvFile(c, STATE);
        String raw = read(sf);
        JSONObject o = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
        JSONArray players = o.optJSONArray("players");
        if (players == null) players = new JSONArray();
        int nextId = o.optInt("nextId", 1);
        for (int i = 0; i < players.length(); i++) {
            nextId = Math.max(nextId, players.getJSONObject(i).optInt("id", 0) + 1);
        }

        int added = 0;
        for (List<String> r : rows) {
            if (ts >= 0) {
                Calendar d = parseDate(get(r, ts));
                if (d == null || d.getTimeInMillis() < since) continue;
            }
            String name = get(r, nom);
            if (name.toLowerCase().startsWith("autre")) name = get(r, autre);
            if (name.isEmpty() || name.toLowerCase().startsWith("nom")) continue;
            boolean t = yes(get(r, tir)), f = yes(get(r, fem));
            int n = 0;
            try { n = Integer.parseInt(get(r, num)); } catch (Exception ignored) { }
            if (!(n > 0 && n < 1000)) n = 0;

            JSONObject ex = null;
            for (int i = 0; i < players.length(); i++) {
                JSONObject p = players.getJSONObject(i);
                if (nrm(p.optString("n")).equals(nrm(name))) { ex = p; break; }
            }
            // forfait : case « Forfait ? » cochée, ou « Présence » qui dit forfait / absent
            boolean forfait = yes(get(r, forf)) || get(r, pres).toLowerCase().matches("(?s).*(forfait|absent).*");
            boolean hasStatus = forf >= 0 || pres >= 0;
            if (hasStatus && forfait) {
                if (ex != null) ex.put("in", false); // il ne vient pas cette semaine
                continue;                            // sans forfait, on n'ajoute pas
            }
            if (ex != null) {
                ex.put("in", true);
                if (t) ex.put("r", "T");
                if (f) ex.put("f", true);
                if (n > 0) ex.put("num", n);
            } else {
                JSONObject p = new JSONObject();
                p.put("id", nextId++);
                p.put("n", name);
                p.put("r", t ? "T" : "");
                p.put("f", f);
                p.put("in", true);
                p.put("p", false);
                if (n > 0) p.put("num", n);
                players.put(p);
                added++;
            }
        }
        o.put("players", players);
        o.put("nextId", nextId);
        write(sf, o.toString());
        // l'appli recharge la liste a son prochain affichage
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("bg", true).apply();
    }

    static int find(List<String> head, String re, String ex, int def) {
        for (int i = 0; i < head.size(); i++) {
            String h = head.get(i).toLowerCase();
            if (h.matches("(?s).*(" + re + ").*") && (ex == null || !h.matches("(?s).*(" + ex + ").*"))) return i;
        }
        return def;
    }

    static String get(List<String> r, int i) {
        return i >= 0 && i < r.size() && r.get(i) != null ? r.get(i).trim() : "";
    }
}
