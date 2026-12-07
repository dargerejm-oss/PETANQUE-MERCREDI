package com.example.petanqueauto

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.File

/** Photos des joueurs, rangées par nom (sans accents, en minuscules). */
object Photos {

    private fun dossier(context: Context): File =
        File(context.filesDir, "photos").apply { mkdirs() }

    fun cle(nom: String): String =
        normaliser(nom).replace(Regex("[^a-z0-9]+"), "_").trim('_')

    fun fichier(context: Context, nom: String): File =
        File(dossier(context), cle(nom) + ".jpg")

    /**
     * Lit une sauvegarde de PÉTANQUE MERCREDI et enregistre la photo de chaque joueur.
     * Renvoie le nombre de photos importées.
     */
    fun importerSauvegarde(context: Context, json: String): Int {
        val racine = JSONObject(json)
        val s = racine.getJSONObject("S")
        val joueurs = s.getJSONArray("players")

        val nomParId = HashMap<String, String>()
        for (i in 0 until joueurs.length()) {
            val j = joueurs.getJSONObject(i)
            nomParId[j.get("id").toString()] = j.getString("n")
        }

        val avm = racine.optJSONObject("AVM") ?: return 0
        var n = 0
        for (id in avm.keys()) {
            val nom = nomParId[id] ?: continue
            val data = avm.getString(id)
            val debut = data.indexOf("base64,")
            if (debut < 0) continue
            val octets = Base64.decode(data.substring(debut + 7), Base64.DEFAULT)
            fichier(context, nom).writeBytes(octets)
            n++
        }
        return n
    }
}
