package com.example.petanqueauto

import android.content.Context

enum class Action { INSCRIT, ANNULE, RIEN }

data class Verdict(val action: Action, val invites: Int)

/** Règles de comptage, partagées entre les notifications LINE et la lecture des captures. */
object Regles {

    private val MOTS_INSCRIT = listOf(
        "je viens", "present", "je serai la", "inscrit", "je joue", "ok pour", "+1", "+2"
    )

    private val MOTS_ANNULE = listOf(
        "je ne viens pas", "je ne serai pas la", "absent", "annule", "j'annule", "desole je ne peux pas"
    )

    /** Dit ce que signifie un message : inscription, annulation, ou rien. Le refus est testé en premier. */
    fun classer(message: String): Verdict {
        val t = normaliser(message)
        val annule = MOTS_ANNULE.any { t.contains(it) }
        val inscrit = !annule && MOTS_INSCRIT.any { t.contains(it) }
        val invites = Regex("\\+\\s?([1-9])").find(t)?.groupValues?.get(1)?.toInt() ?: 0
        return when {
            annule -> Verdict(Action.ANNULE, 0)
            inscrit -> Verdict(Action.INSCRIT, invites)
            else -> Verdict(Action.RIEN, 0)
        }
    }

    /** Applique un message à la liste de la semaine. Chaque nom n'est compté qu'une fois. */
    @Synchronized
    fun appliquer(context: Context, semaine: String, expediteur: String, message: String, heure: String): Action {
        val verdict = classer(message)
        val nom = expediteur.trim()
        if (verdict.action == Action.RIEN || nom.isEmpty()) return Action.RIEN

        var etat = Stockage.lire(context)
        if (etat.semaine != semaine) {
            etat = Etat(semaine, LinkedHashMap(), LinkedHashMap())
        }

        if (verdict.action == Action.ANNULE) {
            etat.inscrits.remove(nom)
            etat.annules.getOrPut(nom) { heure }
        } else {
            val ancien = etat.inscrits[nom]
            etat.annules.remove(nom)
            etat.inscrits[nom] = Inscrit(
                nom = nom,
                heure = ancien?.heure ?: heure,
                invites = if (verdict.invites > 0) verdict.invites else (ancien?.invites ?: 0)
            )
        }
        Stockage.ecrire(context, etat)
        return verdict.action
    }
}
