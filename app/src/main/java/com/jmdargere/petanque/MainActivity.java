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

        web.loadUrl(HOME);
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
