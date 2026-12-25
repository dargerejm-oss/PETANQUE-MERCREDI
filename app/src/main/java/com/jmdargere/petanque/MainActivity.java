package com.jmdargere.petanque;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.window.OnBackInvokedDispatcher;

import androidx.webkit.WebViewAssetLoader;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * PETANQUE MERCREDI : la page du tournoi dans une vraie appli Android.
 * La page est servie depuis les fichiers de l'appli (aucune connexion necessaire).
 * Seule connexion internet : la verification de mise a jour (version.json sur GitHub).
 */
public class MainActivity extends Activity {

    static final String HOME = "https://appassets.androidplatform.net/assets/index.html";
    static final String VERSION_URL =
            "https://github.com/dargerejm-oss/PETANQUE-MERCREDI/releases/latest/download/version.json";
    static final String APK_URL =
            "https://github.com/dargerejm-oss/PETANQUE-MERCREDI/releases/latest/download/PETANQUE_MERCREDI.apk";

    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private Uri camUri;
    private boolean pendingFetch;
    private android.speech.tts.TextToSpeech tts;
    private boolean ttsReady;
    private String ttsPending;
    /* annonce d'un score : prévenir la page quand la voix a fini de parler */
    private boolean annonceRetour = false;
    /* Voix plus forte : chaque phrase est synthétisée dans un fichier puis jouée avec un gain */
    private static final int GAIN_VOIX_MB = 900; /* +9 dB, sans déformer */
    private final java.util.ArrayDeque<String> aDire = new java.util.ArrayDeque<>();
    private android.media.MediaPlayer voixMp;
    private android.media.audiofx.LoudnessEnhancer voixGain;
    private final android.os.Handler voixHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private int numVoix = 0;
    private java.io.File fichierVoix;
    static final int REQ_FILE = 7;
    static final int REQ_SCAN = 9;
    static final int REQ_VOICE = 8;
    static final int REQ_MIC = 31;
    /* score a la voix : ecoute directe, sans la fenetre Google, plusieurs propositions */
    private android.speech.SpeechRecognizer vsr;

    private void jsVsc(String ev, String data) {
        final String code = "window.__jmVsc&&window.__jmVsc(" + org.json.JSONObject.quote(ev) + ","
                + org.json.JSONObject.quote(data == null ? "" : data) + ")";
        runOnUiThread(() -> web.evaluateJavascript(code, null));
    }

    private void vscEcoute() {
        try {
            if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) { jsVsc("error", "indispo"); return; }
            if (vsr != null) { try { vsr.destroy(); } catch (Exception e) { } }
            vsr = android.speech.SpeechRecognizer.createSpeechRecognizer(this);
            vsr.setRecognitionListener(new android.speech.RecognitionListener() {
                public void onReadyForSpeech(Bundle b) { jsVsc("ready", ""); }
                public void onBeginningOfSpeech() { jsVsc("begin", ""); }
                public void onRmsChanged(float v) { }
                public void onBufferReceived(byte[] b) { }
                public void onEndOfSpeech() { jsVsc("end", ""); }
                public void onError(int err) { jsVsc("error", String.valueOf(err)); }
                public void onPartialResults(Bundle b) {
                    java.util.ArrayList<String> r = b.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
                    if (r != null && !r.isEmpty()) jsVsc("partial", r.get(0));
                }
                public void onResults(Bundle b) {
                    java.util.ArrayList<String> r = b.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
                    org.json.JSONArray a = new org.json.JSONArray();
                    if (r != null) for (String s : r) a.put(s);
                    jsVsc("results", a.toString());
                }
                public void onEvent(int t, Bundle b) { }
            });
            Intent i = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "fr-FR");
            i.putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 5);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 5000L);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            vsr.startListening(i);
        } catch (Exception e) {
            jsVsc("error", "indispo");
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_MIC) {
            if (res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) vscEcoute();
            else jsVsc("error", "perm");
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        /* autorise les notifications (Android 13 et plus) pour l'alerte des messages LINE */
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 77);
        }
        super.onCreate(b);
        FormSync.schedule(this);
        // l'ecran reste allume pendant le tournoi
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        web = new WebView(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#14532D"));
        root.addView(web, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        web.setBackgroundColor(Color.parseColor("#14532D"));

        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        web.addJavascriptInterface(new Bridge(), "JMNative");
        web.setHapticFeedbackEnabled(false);

        pendingFetch = getIntent() != null && getIntent().getBooleanExtra("fetch", false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                if (pendingFetch) {
                    pendingFetch = false;
                    v.evaluateJavascript("window.__jmAutoFetch&&window.__jmAutoFetch()", null);
                }
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return loader.shouldInterceptRequest(r.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("appassets.androidplatform.net".equals(u.getHost())) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception ignored) {
                }
                return true;
            }
        });

        // choix d'une photo (galerie / appareil photo) pour la photo des equipes gagnantes
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb,
                                             FileChooserParams params) {
                if (fileCb != null) {
                    fileCb.onReceiveValue(null);
                }
                fileCb = cb;
                try {
                    Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    String[] acc = params == null ? null : params.getAcceptTypes();
                    boolean isImg = acc == null || acc.length == 0 || acc[0] == null
                            || acc[0].isEmpty() || acc[0].startsWith("image");
                    pick.setType(isImg ? "image/*" : "*/*");
                    Intent ch = Intent.createChooser(pick, isImg ? "Photo des equipes" : "Fichier");
                    try {
                        if (!isImg) {
                            throw new Exception("pas de camera");
                        }
                        java.io.File f = new java.io.File(getCacheDir(), "photos");
                        f.mkdirs();
                        f = new java.io.File(f, "cam_" + System.currentTimeMillis() + ".jpg");
                        camUri = androidx.core.content.FileProvider.getUriForFile(
                                MainActivity.this, getPackageName() + ".fp", f);
                        Intent cam = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
                        cam.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, camUri);
                        cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        ch.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{cam});
                    } catch (Exception e) {
                        camUri = null;
                    }
                    startActivityForResult(ch, REQ_FILE);
                } catch (Exception e) {
                    fileCb = null;
                    cb.onReceiveValue(null);
                }
                return true;
            }
        });

        web.loadUrl(HOME);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (i != null && i.getBooleanExtra("fetch", false) && web != null) {
            web.evaluateJavascript("window.__jmAutoFetch&&window.__jmAutoFetch()", null);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { if (vsr != null) { vsr.destroy(); vsr = null; } } catch (Exception e) { }
        libererVoix();
        if (tts != null) {
            tts.shutdown();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        FormSync.foreground = true;
        android.content.SharedPreferences fsp = getSharedPreferences(FormSync.PREFS, MODE_PRIVATE);
        if (fsp.getBoolean("bg", false)) {
            fsp.edit().putBoolean("bg", false).apply();
            if (web != null) web.reload();
        }
        if (web != null) {
            web.evaluateJavascript("window.__jmLine&&window.__jmLine()", null);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        FormSync.foreground = false;
    }

    /* Envoi du fichier vocal avec sa légende (même message) : LINE directement, sinon le menu de partage */
    private void startVoiceShare(Uri u, String caption) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("audio/wav");
            i.putExtra(Intent.EXTRA_STREAM, u);
            i.putExtra(Intent.EXTRA_TEXT, caption);
            i.putExtra(Intent.EXTRA_SUBJECT, caption);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                i.setPackage("jp.naver.line.android");
                startActivity(i);
            } catch (Exception noLine) {
                i.setPackage(null);
                startActivity(Intent.createChooser(i, "Envoyer vers..."));
            }
        } catch (Exception ignored) {
        }
    }

    /* Lit le texte des captures (sur le telephone, sans internet) et envoie a la page web
       les lignes avec leur position, plus une version reduite de chaque capture. */
    private boolean paperScan = false;

    /* page écrite à la main : agrandie, en gris, contraste renforcé pour aider la lecture */
    private android.graphics.Bitmap prepPaper(Uri u) throws Exception {
        android.graphics.Bitmap b;
        try (InputStream is = getContentResolver().openInputStream(u)) {
            b = android.graphics.BitmapFactory.decodeStream(is);
        }
        if (b.getWidth() < 1600) {
            int hh = b.getHeight() * 1600 / b.getWidth();
            b = android.graphics.Bitmap.createScaledBitmap(b, 1600, hh, true);
        }
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(b.getWidth(), b.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(out);
        android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
        cm.setSaturation(0f);
        cm.postConcat(new android.graphics.ColorMatrix(new float[]{
                1.6f, 0, 0, 0, -60,
                0, 1.6f, 0, 0, -60,
                0, 0, 1.6f, 0, -60,
                0, 0, 0, 1, 0}));
        android.graphics.Paint p = new android.graphics.Paint();
        p.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
        c.drawColor(android.graphics.Color.WHITE);
        c.drawBitmap(b, 0, 0, p);
        return out;
    }

    private void scanUris(java.util.ArrayList<Uri> uris) {
        final boolean paper = paperScan;
        paperScan = false;
        final String cb = paper ? "window.__jmPaper&&window.__jmPaper(" : "window.__jmScan&&window.__jmScan(";
        try {
            org.json.JSONArray imgs = new org.json.JSONArray();
            com.google.mlkit.vision.text.TextRecognizer rec = TextRecognition.getClient(
                    new TextRecognizerOptions.Builder().build());
            for (Uri u : uris) {
                InputImage in = paper ? InputImage.fromBitmap(prepPaper(u), 0) : InputImage.fromFilePath(this, u);
                Text t = com.google.android.gms.tasks.Tasks.await(rec.process(in));
                android.graphics.Bitmap full;
                try (InputStream is = getContentResolver().openInputStream(u)) {
                    full = android.graphics.BitmapFactory.decodeStream(is);
                }
                android.graphics.Bitmap sc = full;
                if (full.getWidth() > 720) {
                    int hh = full.getHeight() * 720 / full.getWidth();
                    sc = android.graphics.Bitmap.createScaledBitmap(full, 720, hh, true);
                }
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                sc.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, bo);
                org.json.JSONObject im = new org.json.JSONObject();
                im.put("w", in.getWidth());
                im.put("h", in.getHeight());
                im.put("b64", android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP));
                org.json.JSONArray lines = new org.json.JSONArray();
                for (Text.TextBlock b : t.getTextBlocks()) {
                    for (Text.Line ln : b.getLines()) {
                        android.graphics.Rect r = ln.getBoundingBox();
                        if (r == null) {
                            continue;
                        }
                        org.json.JSONObject o = new org.json.JSONObject();
                        o.put("t", ln.getText());
                        o.put("x", r.left);
                        o.put("y", r.top);
                        o.put("r", r.right);
                        o.put("b", r.bottom);
                        lines.put(o);
                    }
                }
                im.put("lines", lines);
                imgs.put(im);
            }
            org.json.JSONObject root = new org.json.JSONObject();
            root.put("imgs", imgs);
            final String js = cb + org.json.JSONObject.quote(root.toString()) + ")";
            runOnUiThread(() -> web.evaluateJavascript(js, null));
        } catch (Exception e) {
            final String js = cb + org.json.JSONObject.quote("{\"err\":\"" + e.getClass().getSimpleName() + "\"}") + ")";
            runOnUiThread(() -> web.evaluateJavascript(js, null));
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_VOICE) {
            String txt = "";
            if (res == RESULT_OK && data != null) {
                java.util.ArrayList<String> r = data.getStringArrayListExtra(
                        android.speech.RecognizerIntent.EXTRA_RESULTS);
                if (r != null && !r.isEmpty()) {
                    txt = r.get(0);
                }
            }
            web.evaluateJavascript("window.__jmVoice&&window.__jmVoice("
                    + org.json.JSONObject.quote(txt) + ")", null);
            return;
        }
        if (req == REQ_SCAN) {
            final java.util.ArrayList<Uri> uris = new java.util.ArrayList<>();
            if (res == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    for (int k = 0; k < data.getClipData().getItemCount(); k++) {
                        uris.add(data.getClipData().getItemAt(k).getUri());
                    }
                } else if (data.getData() != null) {
                    uris.add(data.getData());
                }
            }
            if (!uris.isEmpty()) {
                new Thread(() -> scanUris(uris)).start();
            }
            return;
        }
        if (req != REQ_FILE || fileCb == null) {
            return;
        }
        Uri[] r = null;
        if (res == RESULT_OK && (data == null || (data.getData() == null && data.getClipData() == null))
                && camUri != null) {
            r = new Uri[]{camUri};
        } else if (res == RESULT_OK && data != null) {
            if (data.getData() != null) {
                r = new Uri[]{data.getData()};
            } else if (data.getClipData() != null && data.getClipData().getItemCount() > 0) {
                r = new Uri[]{data.getClipData().getItemAt(0).getUri()};
            }
        }
        fileCb.onReceiveValue(r);
        fileCb = null;
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    private void handleBack() {
        // la page ferme d'abord ses fenetres ; sinon on quitte
        web.evaluateJavascript("window.__jmBack?window.__jmBack():0", v -> {
            if (!"1".equals(v)) {
                finish();
            }
        });
    }

    /* Choisit la meilleure voix francaise installee (qualite la plus haute, France d'abord). */
    private void pickBestVoice() {
        try {
            android.speech.tts.Voice best = null;
            int bestScore = Integer.MIN_VALUE;
            java.util.Set<android.speech.tts.Voice> all = tts.getVoices();
            if (all != null) {
                for (android.speech.tts.Voice v : all) {
                    java.util.Locale l = v.getLocale();
                    if (l == null || !"fra".equals(l.getISO3Language()) && !"fr".equals(l.getLanguage())) {
                        continue;
                    }
                    if (v.getFeatures() != null && v.getFeatures().contains("notInstalled")) {
                        continue;
                    }
                    int score = v.getQuality() * 2 - v.getLatency();
                    if ("FR".equals(l.getCountry())) {
                        score += 300;
                    }
                    if (!v.isNetworkConnectionRequired()) {
                        score += 150; /* marche aussi sans Internet */
                    }
                    if (score > bestScore) {
                        bestScore = score;
                        best = v;
                    }
                }
            }
            if (best != null) {
                tts.setVoice(best);
            } else {
                tts.setLanguage(java.util.Locale.FRANCE);
            }
        } catch (Exception e) {
            tts.setLanguage(java.util.Locale.FRANCE);
        }
        tts.setSpeechRate(0.82f); /* un peu plus lent */
        tts.setPitch(0.97f);
    }

    /* Lit le texte phrase par phrase, avec de vraies pauses : plus net et plus facile a suivre. */
    private void say(String text) {
        String clean = text
                .replaceAll("[\\u2600-\\u27BF\\uD83C-\\uDBFF\\uDC00-\\uDFFF]", " ")
                .replace("&", " et ")
                .replaceAll("\\s+", " ")
                .trim();
        String[] parts = clean.split("(?<=[.!?:;])\\s+");
        arreterVoix();
        for (String p : parts) {
            String q = p.trim();
            if (!q.isEmpty()) {
                aDire.add(q.replace(",", " , "));
            }
        }
        tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
            @Override public void onStart(String id) {}
            @Override public void onDone(String id) {
                runOnUiThread(() -> jouerVoix());
            }
            @Override public void onError(String id) {
                runOnUiThread(() -> suivantVoix());
            }
        });
        suivantVoix();
    }

    /* Synthétise la phrase suivante dans un fichier. */
    private void suivantVoix() {
        String q = aDire.poll();
        if (q == null) {
            if (annonceRetour) { annonceRetour = false; jsVsc("said", ""); }
            return;
        }
        fichierVoix = new java.io.File(getCacheDir(), "voix" + (numVoix++ % 4) + ".wav");
        tts.synthesizeToFile(q, null, fichierVoix, "v" + numVoix);
    }

    /* Joue le fichier de la phrase avec le gain, puis enchaîne après une courte pause. */
    private void jouerVoix() {
        try {
            libererVoix();
            voixMp = new android.media.MediaPlayer();
            voixMp.setAudioAttributes(new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build());
            voixMp.setDataSource(fichierVoix.getAbsolutePath());
            voixMp.prepare();
            try {
                voixGain = new android.media.audiofx.LoudnessEnhancer(voixMp.getAudioSessionId());
                voixGain.setTargetGain(GAIN_VOIX_MB);
                voixGain.setEnabled(true);
            } catch (Exception ignored) {
                voixGain = null;
            }
            voixMp.setOnCompletionListener(m -> {
                libererVoix();
                voixHandler.postDelayed(this::suivantVoix, 450);
            });
            voixMp.start();
        } catch (Exception e) {
            libererVoix();
            suivantVoix();
        }
    }

    private void libererVoix() {
        try {
            if (voixGain != null) voixGain.release();
        } catch (Exception ignored) {
        }
        voixGain = null;
        try {
            if (voixMp != null) voixMp.release();
        } catch (Exception ignored) {
        }
        voixMp = null;
    }

    private void arreterVoix() {
        voixHandler.removeCallbacksAndMessages(null);
        aDire.clear();
        libererVoix();
        try {
            tts.stop();
        } catch (Exception ignored) {
        }
    }

    /* Amplifie un WAV 16 bits (PCM) : utilisé pour les fichiers d'annonce envoyés. */
    private static void amplifierWav(java.io.File f, float gain) {
        try {
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            int i = 12;
            while (i + 8 <= b.length) {
                String id = new String(b, i, 4, "US-ASCII");
                int len = (b[i + 4] & 0xff) | (b[i + 5] & 0xff) << 8 | (b[i + 6] & 0xff) << 16 | (b[i + 7] & 0xff) << 24;
                if ("data".equals(id)) {
                    int fin = Math.min(b.length, i + 8 + len);
                    for (int k = i + 8; k + 1 < fin; k += 2) {
                        int v = (short) ((b[k] & 0xff) | (b[k + 1] << 8));
                        v = Math.round(v * gain);
                        if (v > 32767) v = 32767;
                        if (v < -32768) v = -32768;
                        b[k] = (byte) (v & 0xff);
                        b[k + 1] = (byte) ((v >> 8) & 0xff);
                    }
                    java.nio.file.Files.write(f.toPath(), b);
                    return;
                }
                i += 8 + len + (len & 1);
            }
        } catch (Exception ignored) {
        }
    }

    private long myVersionCode() {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                return getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode();
            }
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private String myVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    class Bridge {
        /* lecture de la feuille par l'appli elle-meme (pas de blocage du navigateur), puis rechargement de la page */
        @JavascriptInterface
        public void formNow(final String url) {
            new Thread(() -> {
                try {
                    FormSync.runNow(MainActivity.this, url == null ? "" : url.trim());
                    runOnUiThread(() -> { if (web != null) web.reload(); });
                } catch (Exception e) {
                    runOnUiThread(() -> { if (web != null) web.evaluateJavascript("toast('Lecture de la feuille impossible. Vérifiez le lien et la connexion.')", null); });
                }
            }).start();
        }

        /* stockage des donnees de la page dans des fichiers de l'appli (pas de limite de 5 Mo) */
        private java.io.File kvFile(String key) {
            java.io.File dir = new java.io.File(getFilesDir(), "kv");
            if (!dir.exists()) dir.mkdirs();
            return new java.io.File(dir, key.replaceAll("[^A-Za-z0-9_-]", "_") + ".json");
        }

        @JavascriptInterface
        public void kvSet(String key, String value) {
            try {
                java.io.FileOutputStream o = new java.io.FileOutputStream(kvFile(key));
                o.write(value.getBytes("UTF-8"));
                o.close();
            } catch (Exception ignored) {
            }
        }

        @JavascriptInterface
        public String kvGet(String key) {
            try {
                java.io.File f = kvFile(key);
                if (!f.exists()) return "";
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                return bo.toString("UTF-8");
            } catch (Exception e) {
                return "";
            }
        }

        /* envoie un texte vers une autre appli (LINE, WhatsApp, SMS...) */
        @JavascriptInterface
        public void share(final String text) {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    startActivity(Intent.createChooser(i, "Envoyer vers..."));
                } catch (Exception ignored) {
                }
            });
        }

        @JavascriptInterface
        public void vibrate(int ms) {
            try {
                Vibrator vib = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (vib == null) {
                    return;
                }
                if (Build.VERSION.SDK_INT >= 26) {
                    vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    vib.vibrate(ms);
                }
            } catch (Exception ignored) {
            }
        }

        /* partage plusieurs images d'un coup (JSON : [{name,mime,b64}]) vers LINE, WhatsApp... */
        @JavascriptInterface
        public void shareFiles(final String filesJson, final String mime) {
            runOnUiThread(() -> {
                try {
                    org.json.JSONArray a = new org.json.JSONArray(filesJson);
                    java.util.ArrayList<Uri> uris = new java.util.ArrayList<>();
                    java.io.File dir = new java.io.File(getCacheDir(), "photos");
                    dir.mkdirs();
                    for (int k = 0; k < a.length(); k++) {
                        org.json.JSONObject o = a.getJSONObject(k);
                        byte[] data = android.util.Base64.decode(o.getString("b64"), android.util.Base64.DEFAULT);
                        java.io.File f = new java.io.File(dir, o.getString("name").replaceAll("[^A-Za-z0-9._-]", "_"));
                        try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                            out.write(data);
                        }
                        uris.add(androidx.core.content.FileProvider.getUriForFile(
                                MainActivity.this, getPackageName() + ".fp", f));
                    }
                    Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE);
                    i.setType(mime);
                    i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(i, "Envoyer vers..."));
                } catch (Exception ignored) {
                }
            });
        }

        /* partage un fichier (PDF, image) fourni en base64 vers LINE, WhatsApp, mail... */
        @JavascriptInterface
        public void shareFile(final String b64, final String name, final String mime) {
            shareFileTo(b64, name, mime, null);
        }

        /* partage un fichier vers une appli précise (WhatsApp, LINE). Si elle n'est pas installée ou pkg est vide : choix normal */
        @JavascriptInterface
        public void shareFileTo(final String b64, final String name, final String mime, final String pkg) {
            runOnUiThread(() -> {
                try {
                    byte[] data = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                    java.io.File dir = new java.io.File(getCacheDir(), "photos");
                    dir.mkdirs();
                    java.io.File f = new java.io.File(dir, name.replaceAll("[^A-Za-z0-9._-]", "_"));
                    try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                        o.write(data);
                    }
                    Uri u = androidx.core.content.FileProvider.getUriForFile(
                            MainActivity.this, getPackageName() + ".fp", f);
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType(mime);
                    i.putExtra(Intent.EXTRA_STREAM, u);
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    if (pkg != null) i.setPackage(pkg);
                    try {
                        startActivity(i);
                    } catch (android.content.ActivityNotFoundException e) {
                        i.setPackage(null);
                        startActivity(Intent.createChooser(i, "Envoyer vers..."));
                    }
                } catch (Exception ignored) {
                }
            });
        }

        /* ---- annonce vocale d'une partie : fichier WAV (voix du téléphone) envoyé à LINE ---- */
        @JavascriptInterface
        public void shareSpeech(final String text, final String name, final String caption) {
            runOnUiThread(() -> {
                final java.io.File dir = new java.io.File(getCacheDir(), "photos");
                dir.mkdirs();
                final java.io.File f = new java.io.File(dir, name.replaceAll("[\\\\/:*?\"<>|]", "_"));
                final android.speech.tts.TextToSpeech[] tts = new android.speech.tts.TextToSpeech[1];
                tts[0] = new android.speech.tts.TextToSpeech(MainActivity.this, status -> {
                    if (status != android.speech.tts.TextToSpeech.SUCCESS) {
                        tts[0].shutdown();
                        return;
                    }
                    tts[0].setLanguage(java.util.Locale.FRENCH);
                    tts[0].setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                        @Override public void onStart(String id) {}
                        @Override public void onDone(String id) {
                            runOnUiThread(() -> {
                                tts[0].shutdown();
                                try {
                                    Uri u = androidx.core.content.FileProvider.getUriForFile(
                                            MainActivity.this, getPackageName() + ".fp", f);
                                    startVoiceShare(u, caption);
                                } catch (Exception ignored) {
                                }
                            });
                        }
                        @Override public void onError(String id) {
                            runOnUiThread(() -> tts[0].shutdown());
                        }
                    });
                    tts[0].synthesizeToFile(text, null, f, "annonce");
                });
            });
        }

        /* dernier fichier WAV préparé (annonce vocale), envoyé par shareLastVoice */
        private volatile java.io.File lastVoice = null;

        /* ---- partie : PDF + annonce vocale (WAV) envoyés ensemble dans un seul partage (LINE) ---- */
        @JavascriptInterface
        public void shareSpeechPdf(final String text, final String name, final String caption, final String pdfB64, final String pdfName, final String target, final String to) {
            runOnUiThread(() -> {
                try {
                    java.io.File dir = new java.io.File(getCacheDir(), "photos");
                    dir.mkdirs();
                    byte[] data = android.util.Base64.decode(pdfB64, android.util.Base64.DEFAULT);
                    final java.io.File pdf = new java.io.File(dir, pdfName.replaceAll("[^A-Za-z0-9._-]", "_"));
                    try (java.io.FileOutputStream o = new java.io.FileOutputStream(pdf)) {
                        o.write(data);
                    }
                    final java.io.File wav = new java.io.File(dir, name.replaceAll("[\\\\/:*?\"<>|]", "_"));
                    speechToFile(text, wav, () -> {
                        try {
                            final String pkg = "wa".equals(target) ? "com.whatsapp" : "mail".equals(target) ? "com.google.android.gm" : "jp.naver.line.android";
                            Uri up = androidx.core.content.FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fp", pdf);
                            Intent ip = new Intent(Intent.ACTION_SEND);
                            ip.setType("application/pdf");
                            ip.putExtra(Intent.EXTRA_STREAM, up);
                            ip.putExtra(Intent.EXTRA_TEXT, caption);
                            ip.putExtra(Intent.EXTRA_SUBJECT, caption);
                            ip.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            if ("mail".equals(target) && to != null && !to.isEmpty()) ip.putExtra(Intent.EXTRA_EMAIL, new String[]{to});
                            /* un seul partage ici (le PDF) : un second partage lancé tout de suite remplace le premier.
                               L'annonce vocale part ensuite, avec le bouton « Envoyer l'annonce vocale ». */
                            lastVoice = wav;
                            sendOne(ip, pkg);
                        } catch (Exception ignored) {
                        }
                    });
                } catch (Exception ignored) {
                }
            });
        }

        /* envoie un fichier vers une appli précise ; sinon, choix normal */
        private void sendOne(Intent i, String pkg) {
            try {
                i.setPackage(pkg);
                startActivity(i);
            } catch (Exception noApp) {
                i.setPackage(null);
                startActivity(Intent.createChooser(i, "Envoyer vers..."));
            }
        }

        /* envoie l'annonce vocale (WAV) préparée par shareSpeechPdf, seule, vers WhatsApp, LINE ou mail */
        @JavascriptInterface
        public void shareLastVoice(final String target) {
            runOnUiThread(() -> {
                final java.io.File wav = lastVoice;
                if (wav == null || !wav.exists()) {
                    android.widget.Toast.makeText(MainActivity.this, "L'annonce vocale n'est pas encore prête, réessayez dans un instant", android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
                try {
                    String pkg = "wa".equals(target) ? "com.whatsapp" : "mail".equals(target) ? "com.google.android.gm" : "jp.naver.line.android";
                    Uri uw = androidx.core.content.FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fp", wav);
                    Intent iw = new Intent(Intent.ACTION_SEND);
                    iw.setType("audio/wav");
                    iw.putExtra(Intent.EXTRA_STREAM, uw);
                    iw.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    sendOne(iw, pkg);
                } catch (Exception ignored) {
                }
            });
        }

        /* synthèse vocale du texte vers un fichier WAV, puis appelle ok (sur le thread UI) */
        private void speechToFile(final String text, final java.io.File f, final Runnable ok) {
            final android.speech.tts.TextToSpeech[] tts = new android.speech.tts.TextToSpeech[1];
            tts[0] = new android.speech.tts.TextToSpeech(MainActivity.this, status -> {
                if (status != android.speech.tts.TextToSpeech.SUCCESS) {
                    tts[0].shutdown();
                    return;
                }
                tts[0].setLanguage(java.util.Locale.FRENCH);
                tts[0].setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                    @Override public void onStart(String id) {}
                    @Override public void onDone(String id) {
                        runOnUiThread(() -> {
                            tts[0].shutdown();
                            amplifierWav(f, 2.0f);
                            ok.run();
                        });
                    }
                    @Override public void onError(String id) {
                        runOnUiThread(() -> tts[0].shutdown());
                    }
                });
                tts[0].synthesizeToFile(text, null, f, "annonce");
            });
        }

        /* ---- inscriptions LINE (notifications du groupe petanque uniquement) ---- */
        @JavascriptInterface
        public boolean lineAllowed() {
            return androidx.core.app.NotificationManagerCompat
                    .getEnabledListenerPackages(MainActivity.this).contains(getPackageName());
        }

        @JavascriptInterface
        public void lineOpenSettings() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                } catch (Exception ignored) {
                }
            });
        }

        /* demande à Android de relancer l'écoute des notifications LINE */
        @JavascriptInterface
        public void lineRebind() {
            try {
                android.service.notification.NotificationListenerService.requestRebind(
                        new android.content.ComponentName(MainActivity.this, LineListener.class));
            } catch (Exception ignored) {
            }
        }

        @JavascriptInterface
        public String lineGet() {
            return getSharedPreferences(LineListener.PREFS, MODE_PRIVATE).getString("q", "[]");
        }

        /* lecture des captures d'ecran LINE (texte + photos) : choix de plusieurs images */
        @JavascriptInterface
        public void lineScan() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.setType("image/*");
                    i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(Intent.createChooser(i, "Choisissez les captures LINE"), REQ_SCAN);
                } catch (Exception ignored) {
                }
            });
        }

        /* lecture d'une page texte (liste papier des inscrits, plusieurs écrans) */
        @JavascriptInterface
        public void linePaper() {
            paperScan = true;
            lineScan();
        }

        /* diagnostic : compteurs des notifications LINE vues (sans contenu de message) */
        @JavascriptInterface
        public String lineStats() {
            android.content.SharedPreferences sp = getSharedPreferences(LineListener.PREFS, MODE_PRIVATE);
            try {
                org.json.JSONObject o = new org.json.JSONObject();
                for (String k : new String[]{"vu", "garde", "autre_groupe", "sans_texte"}) {
                    o.put(k, sp.getInt("st_" + k, 0));
                }
                o.put("dernier", sp.getString("st_dernier", ""));
                o.put("grp", sp.getString("grp", "petanque"));
                return o.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        /* garde seulement les messages LINE captés à partir de ts (ms) ; les plus anciens sont effacés */
        @JavascriptInterface
        public void lineKeepSince(final long ts) {
            try {
                android.content.SharedPreferences sp = getSharedPreferences(LineListener.PREFS, MODE_PRIVATE);
                org.json.JSONArray all = new org.json.JSONArray(sp.getString("q", "[]"));
                org.json.JSONArray keep = new org.json.JSONArray();
                for (int i = 0; i < all.length(); i++) {
                    org.json.JSONObject o = all.getJSONObject(i);
                    if (o.optLong("t", 0) >= ts) keep.put(o);
                }
                sp.edit().putString("q", keep.toString()).apply();
            } catch (Exception ignored) {
            }
        }

        /* nouveau mercredi : efface seulement les messages LINE captés sur ce téléphone (photos gardées, LINE intact) */
        @JavascriptInterface
        public void lineClearMessages() {
            getSharedPreferences(LineListener.PREFS, MODE_PRIVATE).edit().putString("q", "[]").apply();
        }

        @JavascriptInterface
        public void lineClear() {
            getSharedPreferences(LineListener.PREFS, MODE_PRIVATE).edit().putString("q", "[]").putString("av", "{}").apply();
        }

        /* photos LINE des joueurs : {nom: "data:image/jpeg;base64,..."} ; on ignore une photo
           vue chez 3 noms differents ou plus (c'est alors la photo du groupe, pas d'une personne) */
        @JavascriptInterface
        public String lineAvatars() {
            try {
                org.json.JSONObject av = new org.json.JSONObject(
                        getSharedPreferences(LineListener.PREFS, MODE_PRIVATE).getString("av", "{}"));
                java.util.HashMap<String, Integer> cnt = new java.util.HashMap<>();
                java.util.Iterator<String> it = av.keys();
                while (it.hasNext()) {
                    String h = av.getJSONObject(it.next()).optString("h");
                    Integer n = cnt.get(h);
                    cnt.put(h, n == null ? 1 : n + 1);
                }
                org.json.JSONObject out = new org.json.JSONObject();
                it = av.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    org.json.JSONObject o = av.getJSONObject(k);
                    if (cnt.get(o.optString("h")) < 3) {
                        out.put(k, "data:image/jpeg;base64," + o.optString("b"));
                    }
                }
                return out.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public String lineGroup() {
            return getSharedPreferences(LineListener.PREFS, MODE_PRIVATE).getString("grp", "petanque");
        }

        @JavascriptInterface
        public void lineSetGroup(String g) {
            getSharedPreferences(LineListener.PREFS, MODE_PRIVATE).edit().putString("grp", g).apply();
        }

        /* score a la voix : ecoute sans fenetre Google, jusqu'a 5 propositions */
        @JavascriptInterface
        public void voiceScoreStart() {
            runOnUiThread(() -> {
                if (checkSelfPermission("android.permission.RECORD_AUDIO") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, REQ_MIC);
                } else {
                    vscEcoute();
                }
            });
        }

        @JavascriptInterface
        public void voiceScoreStop() {
            runOnUiThread(() -> { try { if (vsr != null) vsr.stopListening(); } catch (Exception e) { } });
        }

        @JavascriptInterface
        public void voiceScoreCancel() {
            runOnUiThread(() -> { try { if (vsr != null) { vsr.cancel(); vsr.destroy(); vsr = null; } } catch (Exception e) { } });
        }

        /* dictee vocale : la reconnaissance vocale d'Android renvoie le texte dit */
        @JavascriptInterface
        public void voiceStart() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                    i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                    i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "fr-FR");
                    i.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Dites les noms...");
                    startActivityForResult(i, REQ_VOICE);
                } catch (Exception e) {
                    web.evaluateJavascript("window.__jmVoice&&window.__jmVoice('')", null);
                }
            });
        }

        /* ---- rappel hebdomadaire (alarme) ---- */
        @JavascriptInterface
        public void alarmSet(final boolean on, final int dow, final int h, final int m) {
            runOnUiThread(() -> {
                getSharedPreferences(AlarmReceiver.PREFS, MODE_PRIVATE).edit()
                        .putBoolean("on", on).putInt("dow", dow).putInt("h", h).putInt("m", m).apply();
                if (on && Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 9);
                }
                AlarmReceiver.schedule(MainActivity.this);
            });
        }

        @JavascriptInterface
        public String alarmGet() {
            android.content.SharedPreferences sp =
                    getSharedPreferences(AlarmReceiver.PREFS, MODE_PRIVATE);
            return (sp.getBoolean("on", false) ? "1" : "0") + "|" + sp.getInt("dow", 4) + "|"
                    + sp.getInt("h", 9) + "|" + sp.getInt("m", 0);
        }

        /* ---- lecture a voix haute (synthese vocale d'Android) ---- */
        @JavascriptInterface
        public void speak(final String text) {
            runOnUiThread(() -> {
                if (tts == null) {
                    ttsPending = text;
                    tts = new android.speech.tts.TextToSpeech(MainActivity.this, st -> {
                        if (st == android.speech.tts.TextToSpeech.SUCCESS) {
                            pickBestVoice();
                            ttsReady = true;
                            if (ttsPending != null) {
                                say(ttsPending);
                                ttsPending = null;
                            }
                        }
                    });
                } else if (ttsReady) {
                    say(text);
                }
            });
        }

        /* annonce d'un score, puis signal "said" à la page quand c'est dit */
        @JavascriptInterface
        public void speakThen(final String text) {
            annonceRetour = true;
            speak(text);
        }

        @JavascriptInterface
        public void closeApp() {
            runOnUiThread(() -> finish());
        }

        @JavascriptInterface
        public void stopSpeak() {
            runOnUiThread(() -> {
                if (tts != null) {
                    tts.stop();
                }
            });
        }

        /* ---- sauvegarde par mail : prepare le mail avec les fichiers joints ---- */
        @JavascriptInterface
        public void mailFiles(final String to, final String subject, final String body,
                              final String filesJson) {
            runOnUiThread(() -> {
                try {
                    org.json.JSONArray a = new org.json.JSONArray(filesJson);
                    java.util.ArrayList<Uri> uris = new java.util.ArrayList<>();
                    java.io.File dir = new java.io.File(getCacheDir(), "photos");
                    dir.mkdirs();
                    for (int i = 0; i < a.length(); i++) {
                        org.json.JSONObject o = a.getJSONObject(i);
                        byte[] d = android.util.Base64.decode(o.getString("b64"),
                                android.util.Base64.DEFAULT);
                        java.io.File f = new java.io.File(dir,
                                o.getString("name").replaceAll("[^A-Za-z0-9._-]", "_"));
                        try (java.io.FileOutputStream fo = new java.io.FileOutputStream(f)) {
                            fo.write(d);
                        }
                        uris.add(androidx.core.content.FileProvider.getUriForFile(
                                MainActivity.this, getPackageName() + ".fp", f));
                    }
                    Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE);
                    i.setType("message/rfc822");
                    i.putExtra(Intent.EXTRA_EMAIL, new String[]{to});
                    i.putExtra(Intent.EXTRA_SUBJECT, subject);
                    i.putExtra(Intent.EXTRA_TEXT, body);
                    i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(i, "Envoyer la sauvegarde par mail"));
                } catch (Exception ignored) {
                }
            });
        }

        /* imprime / enregistre la page en PDF (choisir « Enregistrer au format PDF ») */
        @JavascriptInterface
        public String version() {
            return myVersionName();
        }

        /* mise a jour : lit version.json de la derniere version publiee (rien n'est envoye).
           manuel = true : la page est aussi prevenue quand on a deja la derniere version. */
        @JavascriptInterface
        public void checkUpdate(final boolean manuel) {
            new Thread(() -> {
                try {
                    java.net.HttpURLConnection c =
                            (java.net.HttpURLConnection) new java.net.URL(VERSION_URL).openConnection();
                    c.setInstanceFollowRedirects(true);
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    if (c.getResponseCode() != 200) {
                        if (manuel) {
                            runOnUiThread(() -> web.evaluateJavascript(
                                    "window.__jmUpdateErr&&window.__jmUpdateErr()", null));
                        }
                        return;
                    }
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    try (InputStream in = c.getInputStream()) {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) > 0 && bo.size() < 20000) {
                            bo.write(buf, 0, n);
                        }
                    }
                    org.json.JSONObject j = new org.json.JSONObject(bo.toString("UTF-8"));
                    long latest = j.optLong("versionCode", 0);
                    if (latest > myVersionCode()) {
                        final String arg = org.json.JSONObject.quote(j.toString());
                        runOnUiThread(() -> web.evaluateJavascript(
                                "window.__jmUpdate&&window.__jmUpdate(" + arg + ")", null));
                    } else if (manuel) {
                        runOnUiThread(() -> web.evaluateJavascript(
                                "window.__jmNoUpdate&&window.__jmNoUpdate()", null));
                    }
                } catch (Exception e) {
                    if (manuel) {
                        runOnUiThread(() -> web.evaluateJavascript(
                                "window.__jmUpdateErr&&window.__jmUpdateErr()", null));
                    }
                }
            }).start();
        }

        /* telecharge la nouvelle version (le navigateur s'en charge, puis on ouvre le fichier pour l'installer) */
        @JavascriptInterface
        public void openUpdate() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(APK_URL)));
                } catch (Exception ignored) {
                }
            });
        }
    }
}
