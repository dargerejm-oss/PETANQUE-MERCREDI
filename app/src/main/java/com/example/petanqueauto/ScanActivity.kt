package com.example.petanqueauto

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.FileOutputStream
import java.util.Calendar

/** Une ligne de message repérée sur une capture LINE. */
data class Trouve(
    val nom: String,
    val message: String,
    val heure: String,
    val action: Action,
    val invites: Int,
    val avatar: Bitmap?,
    val semaine: String
)

/**
 * Lit des captures d'écran de LINE (plusieurs à la fois) et propose
 * les inscriptions et annulations trouvées, avec la photo du joueur à côté du nom.
 */
class ScanActivity : Activity() {

    private val trouves = mutableListOf<Trouve>()
    private val cases = mutableListOf<CheckBox>()
    private lateinit var etatTexte: TextView
    private lateinit var liste: LinearLayout

    companion object {
        private const val REQ_CAPTURES = 2
        private val HEURE = Regex("^\\d{1,2}[:h]\\d{2}$")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val racine = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        etatTexte = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.BLACK)
            text = "Choisis une ou plusieurs captures d'écran du groupe LINE Pétanque."
        }
        val boutonChoisir = Button(this).apply {
            text = "📷 Choisir les captures LINE"
            textSize = 18f
            setOnClickListener { choisir() }
        }
        liste = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val defilement = ScrollView(this).apply { addView(liste) }
        val boutonValider = Button(this).apply {
            text = "✅ Ajouter les cases cochées"
            textSize = 18f
            setOnClickListener { valider() }
        }
        racine.addView(etatTexte)
        racine.addView(boutonChoisir)
        racine.addView(defilement, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        racine.addView(boutonValider)
        setContentView(racine)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun choisir() {
        val intention = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intention, REQ_CAPTURES)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_CAPTURES || resultCode != RESULT_OK || data == null) return

        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
        }
        data.data?.let { uris.add(it) }
        if (uris.isEmpty()) return

        etatTexte.text = "Lecture de ${uris.size} capture(s)… patiente."
        Thread {
            val resultat = mutableListOf<Trouve>()
            var erreur: String? = null
            for (uri in uris) {
                try {
                    resultat.addAll(lireCapture(uri))
                } catch (e: Exception) {
                    erreur = e.message ?: e.javaClass.simpleName
                }
            }
            runOnUiThread { afficherResultats(resultat, erreur) }
        }.start()
    }

    /** Reconnaît le texte d'une capture et en extrait les messages du groupe. */
    private fun lireCapture(uri: Uri): List<Trouve> {
        val image = InputImage.fromFilePath(this, uri)
        val recon = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val texte: Text = Tasks.await(recon.process(image))
        val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }

        val lignes = texte.textBlocks.flatMap { it.lines }.mapNotNull { l ->
            val boite = l.boundingBox ?: return@mapNotNull null
            Ligne(l.text.trim(), boite)
        }
        val semaine = Fenetre.lundiDe(Calendar.getInstance())
        val heures = lignes.filter { HEURE.matches(it.texte.replace(" ", "")) }
        val resultats = mutableListOf<Trouve>()

        for (h in heures) {
            // Bulle du message : la ligne texte la plus proche à gauche de l'heure, à la même hauteur
            val bulle = lignes
                .filter { it !== h && !HEURE.matches(it.texte.replace(" ", "")) }
                .filter { it.boite.right <= h.boite.left + h.boite.height() && it.boite.left < h.boite.left }
                .filter { Math.abs(it.boite.centerY() - h.boite.centerY()) < h.boite.height() * 1.6 }
                .maxByOrNull { it.boite.right } ?: continue

            // Pseudo : ligne courte juste au-dessus de la bulle, alignée à gauche
            val pseudo = lignes
                .filter { it !== bulle && it !== h && !HEURE.matches(it.texte.replace(" ", "")) }
                .filter { it.boite.bottom <= bulle.boite.top + bulle.boite.height() / 2 }
                .filter { bulle.boite.top - it.boite.bottom < bulle.boite.height() * 2.5 }
                .filter { Math.abs(it.boite.left - bulle.boite.left) < bulle.boite.height() }
                .maxByOrNull { it.boite.bottom } ?: continue

            val nom = pseudo.texte.trim()
            if (nom.isEmpty() || nom.length > 30) continue

            val regle = Regles.classer(bulle.texte)
            if (regle.action == Action.RIEN) continue

            val heure = h.texte.replace('h', ':').replace(" ", "")
            val avatar = bitmap?.let { decouperAvatar(it, pseudo.boite) }
            resultats.add(Trouve(nom, bulle.texte, heure, regle.action, regle.invites, avatar, semaine))
        }
        return resultats
    }

    private class Ligne(val texte: String, val boite: Rect)

    /** Photo du joueur : la zone à gauche du pseudo (là où LINE affiche l'avatar). */
    private fun decouperAvatar(bitmap: Bitmap, pseudo: Rect): Bitmap? {
        // Carré pris dans la capture originale (pleine résolution, pas de réduction)
        val taille = (pseudo.height() * 3).coerceAtMost(bitmap.height)
        val gauche = (pseudo.left - taille).coerceIn(0, bitmap.width - 1)
        val haut = (pseudo.top + pseudo.height() / 2 - taille / 2).coerceIn(0, bitmap.height - 1)
        val largeur = minOf(taille, bitmap.width - gauche)
        val hauteur = minOf(taille, bitmap.height - haut)
        if (largeur < 40 || hauteur < 40) return null
        return Bitmap.createBitmap(bitmap, gauche, haut, largeur, hauteur)
    }

    private fun afficherResultats(resultat: List<Trouve>, erreur: String?) {
        trouves.clear()
        trouves.addAll(resultat)
        cases.clear()
        liste.removeAllViews()

        if (erreur != null) {
            etatTexte.text = "Une capture n'a pas pu être lue : $erreur"
        }
        if (resultat.isEmpty()) {
            etatTexte.text = "Aucune inscription ni annulation trouvée. " +
                "Vérifie que la capture montre bien les pseudos et les heures."
            return
        }
        etatTexte.text = "${resultat.size} ligne(s) trouvée(s). Décoche celles à ne pas garder."

        for (t in resultat) {
            val ligne = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            t.avatar?.let { bmp ->
                ligne.addView(android.widget.ImageView(this).apply {
                    setImageBitmap(bmp)
                    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                })
            }
            val cocher = CheckBox(this).apply {
                isChecked = true
                text = ""
            }
            cases.add(cocher)
            ligne.addView(cocher)
            val libelle = if (t.action == Action.INSCRIT) {
                val plus = if (t.invites > 0) " +${t.invites}" else ""
                "✅ ${t.nom}$plus — ${t.heure}\n« ${t.message} »"
            } else {
                "❌ ${t.nom} annule — ${t.heure}\n« ${t.message} »"
            }
            ligne.addView(TextView(this).apply {
                text = libelle
                textSize = 15f
                setTextColor(Color.BLACK)
                setTypeface(typeface, Typeface.NORMAL)
            })
            liste.addView(ligne)
        }
    }

    private fun valider() {
        if (trouves.isEmpty()) return
        var ajoutes = 0
        for ((i, t) in trouves.withIndex()) {
            if (!cases[i].isChecked) continue
            val action = Regles.appliquer(this, t.semaine, t.nom, t.message, t.heure)
            if (action != Action.RIEN) ajoutes++
            if (t.avatar != null && !Photos.fichier(this, t.nom).exists()) {
                FileOutputStream(Photos.fichier(this, t.nom)).use { out ->
                    t.avatar.compress(Bitmap.CompressFormat.JPEG, 100, out)
                }
            }
        }
        Toast.makeText(this, "$ajoutes ligne(s) enregistrée(s)", Toast.LENGTH_LONG).show()
        setResult(RESULT_OK)
        finish()
    }
}
