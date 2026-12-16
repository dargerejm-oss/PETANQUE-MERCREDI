package com.example.petanqueauto

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar

class MainActivity : Activity() {

    companion object {
        private const val REQ_SAUVEGARDE = 1
    }

    private val handler = Handler(Looper.getMainLooper())
    private val rafraichir = object : Runnable {
        override fun run() {
            afficher()
            handler.postDelayed(this, 2000)
        }
    }

    private lateinit var bandeau: TextView
    private lateinit var total: TextView
    private lateinit var statut: TextView
    private lateinit var listeInscrits: LinearLayout
    private lateinit var listeAnnules: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        construireEcran()
        if (!accesNotificationsAutorise()) {
            AlertDialog.Builder(this)
                .setTitle("Autorisation nécessaire")
                .setMessage("Autorise Pétanque Auto à lire les notifications, sinon elle ne peut pas compter.")
                .setPositiveButton("OK") { _, _ -> ouvrirReglagesNotifications() }
                .setCancelable(false)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(rafraichir)
        MiseAJour.verifier(this)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(rafraichir)
    }

    private fun dp(valeur: Int): Int = (valeur * resources.displayMetrics.density).toInt()

    private fun texte(taille: Float, couleur: Int = Color.BLACK, gras: Boolean = false): TextView =
        TextView(this).apply {
            textSize = taille
            setTextColor(couleur)
            if (gras) setTypeface(null, Typeface.BOLD)
            setPadding(0, 16, 0, 16)
        }

    private fun construireEcran() {
        bandeau = texte(20f, Color.WHITE, gras = true).apply {
            setBackgroundColor(Color.RED)
            visibility = View.GONE
            setOnClickListener { ouvrirReglagesNotifications() }
        }
        total = texte(44f, Color.rgb(0, 110, 40), gras = true)
        statut = texte(16f)
        listeInscrits = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listeAnnules = texte(18f, Color.DKGRAY)

        val boutonCopier = Button(this).apply {
            text = "Copier la liste pour LINE"
            textSize = 18f
            setOnClickListener { copierListe() }
        }
        val boutonPdf = Button(this).apply {
            text = "📄 Exporter la liste en PDF (WhatsApp, LINE, mail)"
            textSize = 18f
            setOnClickListener { exporterPdf() }
        }
        val boutonScan = Button(this).apply {
            text = "🖼️ Lire les captures LINE (inscriptions + photos)"
            textSize = 16f
            setOnClickListener { startActivity(Intent(this@MainActivity, ScanActivity::class.java)) }
        }
        val boutonPhotos = Button(this).apply {
            text = "📷 Importer les photos (sauvegarde Mercredi)"
            textSize = 16f
            setOnClickListener { choisirSauvegarde() }
        }
        val boutonEffacer = Button(this).apply {
            text = "Effacer pour la semaine suivante"
            textSize = 18f
            setOnClickListener { confirmerEffacer() }
        }
        val info = texte(16f, Color.rgb(120, 60, 0)).apply {
            text = "IMPORTANT : dans LINE, active « Afficher l'aperçu du message » " +
                "dans les notifications (Réglages > Notifications). " +
                "Sans ça, le texte n'est pas visible et rien ne peut être compté. " +
                "Le chemin exact peut varier selon la version de LINE."
        }

        val racine = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
            addView(bandeau)
            addView(total)
            addView(statut)
            addView(texte(22f, gras = true).apply { text = "Inscrits :" })
            addView(listeInscrits)
            addView(texte(22f, gras = true).apply { text = "Annulés :" })
            addView(listeAnnules)
            addView(boutonScan)
            addView(boutonCopier)
            addView(boutonPdf)
            addView(boutonPhotos)
            addView(boutonEffacer)
            addView(info)
        }
        setContentView(ScrollView(this).apply { addView(racine) })
    }

    /** Une ligne d'inscrit : photo à gauche, nom et heure à droite. */
    private fun ligneInscrit(p: Inscrit, numero: Int): View {
        val photo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { rightMargin = dp(12) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.LTGRAY)
            val fichier = Photos.fichier(this@MainActivity, p.nom)
            if (fichier.exists()) setImageBitmap(BitmapFactory.decodeFile(fichier.absolutePath))
        }
        val nom = TextView(this).apply {
            textSize = 20f
            setTextColor(Color.BLACK)
            text = "$numero. ${p.nom} (${p.heure})" + (if (p.invites > 0) " +${p.invites}" else "")
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            addView(photo)
            addView(nom)
        }
    }

    private fun afficher() {
        val etat = Stockage.lire(this)
        val autorise = accesNotificationsAutorise()
        val actif = Fenetre.semaineSiActive(Calendar.getInstance()) != null
        val nbPersonnes = etat.inscrits.values.sumOf { 1 + it.invites }

        bandeau.visibility = if (autorise) View.GONE else View.VISIBLE
        bandeau.text = "⚠ Accès aux notifications NON autorisé : touche ici pour l'activer."

        total.text = "INSCRITS : $nbPersonnes"

        val etatTexte = if (actif) "🟢 Comptage ACTIF" else "⏸ Hors fenêtre : rien n'est compté"
        val semaineTexte = if (etat.semaine.isEmpty()) "" else "\nSemaine du ${etat.semaine}"
        statut.text = etatTexte + "\nFenêtre : lundi 06h00 → mercredi 15h00" + semaineTexte

        listeInscrits.removeAllViews()
        if (etat.inscrits.isEmpty()) {
            listeInscrits.addView(texte(20f).apply { text = "Personne pour l'instant" })
        } else {
            etat.inscrits.values.forEachIndexed { i, p ->
                listeInscrits.addView(ligneInscrit(p, i + 1))
            }
        }

        listeAnnules.text = if (etat.annules.isEmpty()) {
            "Aucun"
        } else {
            etat.annules.map { (nom, heure) -> "• $nom ($heure)" }.joinToString("\n")
        }
    }

    private fun choisirSauvegarde() {
        val intention = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intention, REQ_SAUVEGARDE)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SAUVEGARDE && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val message = try {
                val contenu = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("fichier vide")
                val n = Photos.importerSauvegarde(this, contenu)
                "$n photo(s) importée(s)"
            } catch (e: Exception) {
                "Fichier non reconnu : choisis la sauvegarde .json de PÉTANQUE MERCREDI"
            }
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            afficher()
        }
    }

    private fun copierListe() {
        val etat = Stockage.lire(this)
        val contenu = buildString {
            appendLine("Inscrits pétanque : ${etat.inscrits.values.sumOf { 1 + it.invites }}")
            etat.inscrits.values.forEachIndexed { i, p ->
                append("${i + 1}. ${p.nom}")
                if (p.invites > 0) append(" (+${p.invites})")
                appendLine()
            }
        }
        val presse = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        presse.setPrimaryClip(ClipData.newPlainText("Pétanque", contenu))
        Toast.makeText(this, "Liste copiée. Colle-la dans LINE.", Toast.LENGTH_LONG).show()
    }

    /** Crée le PDF de la liste et ouvre le menu de partage (WhatsApp, LINE, mail…). */
    private fun exporterPdf() {
        val etat = Stockage.lire(this)
        if (etat.inscrits.isEmpty()) {
            Toast.makeText(this, "Aucun inscrit à exporter", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val fichier = PdfListe.creer(this, etat)
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this, "$packageName.fileprovider", fichier
            )
            val envoi = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(envoi, "Envoyer la liste"))
        } catch (e: Exception) {
            Toast.makeText(this, "PDF impossible : ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmerEffacer() {
        AlertDialog.Builder(this)
            .setTitle("Effacer la liste ?")
            .setMessage("Les inscrits et les annulés seront effacés pour la semaine suivante.")
            .setPositiveButton("Effacer") { _, _ ->
                Stockage.ecrire(this, Etat("", LinkedHashMap(), LinkedHashMap()))
                afficher()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun accesNotificationsAutorise(): Boolean {
        val gestionnaire = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return gestionnaire.isNotificationListenerAccessGranted(
            ComponentName(this, PetanqueListener::class.java)
        )
    }

    private fun ouvrirReglagesNotifications() {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }
}
