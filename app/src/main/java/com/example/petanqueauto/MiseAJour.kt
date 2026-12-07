package com.example.petanqueauto

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Vérifie si une version plus récente est publiée et propose de la télécharger. */
object MiseAJour {

    private const val FICHIER_VERSION =
        "https://github.com/dargerejm-oss/PETANQUE-MERCREDI/releases/download/petanque-auto-apk/version.json"

    fun verifier(activity: Activity) {
        Thread {
            try {
                val c = URL(FICHIER_VERSION).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.instanceFollowRedirects = true
                if (c.responseCode != 200) return@Thread
                val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val derniere = json.optLong("versionCode", 0L)
                val apk = json.optString("apk", "")
                val installee = activity.packageManager
                    .getPackageInfo(activity.packageName, 0).longVersionCode
                if (derniere > installee && apk.isNotEmpty()) {
                    activity.runOnUiThread {
                        if (activity.isFinishing) return@runOnUiThread
                        AlertDialog.Builder(activity)
                            .setTitle("Mise à jour disponible")
                            .setMessage("Une nouvelle version de Pétanque Auto est disponible. La télécharger maintenant ?")
                            .setPositiveButton("Télécharger") { _, _ ->
                                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apk)))
                            }
                            .setNegativeButton("Plus tard", null)
                            .show()
                    }
                }
            } catch (_: Exception) {
                // Pas de connexion ou fichier absent : on ne dérange pas l'utilisateur
            }
        }.start()
    }
}
