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
import android.webkit.WebChromeClient;
import android.print.PrintAttributes;
import android.print.PrintManager;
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
    static final int REQ_FILE = 7;
    static final int REQ_VOICE = 8;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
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

        web.setWebViewClient(new WebViewClient() {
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
                    pick.setType("image/*");
                    Intent ch = Intent.createChooser(pick, "Photo des equipes");
                    try {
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
    protected void onResume() {
        super.onResume();
        if (web != null) {
            web.evaluateJavascript("window.__jmLine&&window.__jmLine()", null);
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

        /* partage un fichier (PDF, image) fourni en base64 vers LINE, WhatsApp, mail... */
        @JavascriptInterface
        public void shareFile(final String b64, final String name, final String mime) {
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
                    startActivity(Intent.createChooser(i, "Envoyer vers..."));
                } catch (Exception ignored) {
                }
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

        @JavascriptInterface
        public String lineGet() {
            return getSharedPreferences(LineListener.PREFS, MODE_PRIVATE).getString("q", "[]");
        }

        @JavascriptInterface
        public void lineClear() {
            getSharedPreferences(LineListener.PREFS, MODE_PRIVATE).edit().putString("q", "[]").apply();
        }

        @JavascriptInterface
        public String lineGroup() {
            return getSharedPreferences(LineListener.PREFS, MODE_PRIVATE).getString("grp", "petanque");
        }

        @JavascriptInterface
        public void lineSetGroup(String g) {
            getSharedPreferences(LineListener.PREFS, MODE_PRIVATE).edit().putString("grp", g).apply();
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

        /* imprime / enregistre la page en PDF (choisir « Enregistrer au format PDF ») */
        @JavascriptInterface
        public void printPdf(final String name) {
            runOnUiThread(() -> {
                try {
                    PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                    pm.print(name, web.createPrintDocumentAdapter(name),
                            new PrintAttributes.Builder().build());
                } catch (Exception ignored) {
                }
            });
        }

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
