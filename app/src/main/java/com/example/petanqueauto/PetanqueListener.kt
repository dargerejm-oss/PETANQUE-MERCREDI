package com.example.petanqueauto

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

const val PAQUET_LINE = "jp.naver.line.android"

/** Minuscules, sans accents : "Pétanque" -> "petanque", "là" -> "la". */
fun normaliser(texte: String): String {
    val minuscules = texte.lowercase().replace('’', '\'')
    return Normalizer.normalize(minuscules, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
}

/** Fenêtre de comptage : lundi 06h00 -> mercredi 15h00 (heure du téléphone). */
object Fenetre {
    private const val DEBUT_MIN = 6 * 60                  // lundi 06:00
    private const val FIN_MIN = 2 * 24 * 60 + 15 * 60     // mercredi 15:00 (exclu)

    /** Date du lundi de la semaine (yyyy-MM-dd) si le moment est dans la fenêtre, sinon null. */
    fun semaineSiActive(moment: Calendar): String? {
        val jour = (moment.get(Calendar.DAY_OF_WEEK) + 5) % 7   // 0 = lundi ... 6 = dimanche
        val minutes = jour * 24 * 60 + moment.get(Calendar.HOUR_OF_DAY) * 60 + moment.get(Calendar.MINUTE)
        if (minutes < DEBUT_MIN || minutes >= FIN_MIN) return null
        return lundiDe(moment)
    }

    /** Date du lundi de la semaine du moment (yyyy-MM-dd), même hors fenêtre. */
    fun lundiDe(moment: Calendar): String {
        val jour = (moment.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val lundi = moment.clone() as Calendar
        lundi.add(Calendar.DAY_OF_MONTH, -jour)
        return SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(lundi.time)
    }
}

data class Inscrit(val nom: String, val heure: String, val invites: Int)

data class Etat(
    val semaine: String,
    val inscrits: LinkedHashMap<String, Inscrit>,
    val annules: LinkedHashMap<String, String>
)

/** Sauvegarde locale (SharedPreferences) : survit aux redémarrages. */
object Stockage {
    private const val FICHIER = "petanque_auto"

    @Synchronized
    fun lire(context: Context): Etat {
        val prefs = context.getSharedPreferences(FICHIER, Context.MODE_PRIVATE)
        val semaine = prefs.getString("semaine", "") ?: ""

        val inscrits = LinkedHashMap<String, Inscrit>()
        val jIns = JSONObject(prefs.getString("inscrits", "{}") ?: "{}")
        for (nom in jIns.keys()) {
            val o = jIns.getJSONObject(nom)
            inscrits[nom] = Inscrit(nom, o.getString("heure"), o.getInt("invites"))
        }

        val annules = LinkedHashMap<String, String>()
        val jAnn = JSONObject(prefs.getString("annules", "{}") ?: "{}")
        for (nom in jAnn.keys()) annules[nom] = jAnn.getString(nom)

        return Etat(semaine, inscrits, annules)
    }

    @Synchronized
    fun ecrire(context: Context, etat: Etat) {
        val jIns = JSONObject()
        for ((nom, i) in etat.inscrits) {
            jIns.put(nom, JSONObject().put("heure", i.heure).put("invites", i.invites))
        }
        val jAnn = JSONObject()
        for ((nom, h) in etat.annules) jAnn.put(nom, h)

        context.getSharedPreferences(FICHIER, Context.MODE_PRIVATE).edit()
            .putString("semaine", etat.semaine)
            .putString("inscrits", jIns.toString())
            .putString("annules", jAnn.toString())
            .apply()
    }
}

class PetanqueListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Uniquement les notifications de LINE
        if (sbn.packageName != PAQUET_LINE) return

        val extras = sbn.notification.extras
        val titre = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val nomConversation = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString() ?: ""
        val sousTitre = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString() ?: ""
        val texte = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: return

        // Règle 2 : uniquement le groupe dont le nom contient "pétanque"
        val estGroupe = listOf(titre, nomConversation, sousTitre)
            .any { normaliser(it).contains("petanque") }
        if (!estGroupe) return

        // Règle 3 : uniquement lundi 06h00 -> mercredi 15h00 (heure d'arrivée du message)
        val moment = Calendar.getInstance().apply { timeInMillis = sbn.postTime }
        val semaine = Fenetre.semaineSiActive(moment) ?: return

        // Règle 4 : expéditeur = "Nom: message" (format habituel d'un groupe)
        val separateur = texte.indexOf(": ")
        if (separateur <= 0 && normaliser(titre).contains("petanque")) return
        val expediteur = (if (separateur > 0) texte.substring(0, separateur) else titre).trim()
        val message = if (separateur > 0) texte.substring(separateur + 2) else texte
        if (expediteur.isEmpty()) return

        val heure = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(sbn.postTime))
        Regles.appliquer(this, semaine, expediteur, message, heure)
    }
}

/** Relance l'écoute des notifications après un redémarrage du téléphone. */
class DemarrageReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            NotificationListenerService.requestRebind(
                ComponentName(context, PetanqueListener::class.java)
            )
        }
    }
}
