package com.example.petanqueauto

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Locale

/** Crée un PDF de la liste des inscrits (format A4), prêt à être partagé. */
object PdfListe {

    fun creer(context: Context, etat: Etat): File {
        val doc = PdfDocument()
        val largeur = 595
        val hauteur = 842
        val titre = Paint().apply { textSize = 24f; isFakeBoldText = true; color = Color.BLACK }
        val gras = Paint().apply { textSize = 16f; isFakeBoldText = true; color = Color.BLACK }
        val normal = Paint().apply { textSize = 15f; color = Color.BLACK }
        val petit = Paint().apply { textSize = 12f; color = Color.DKGRAY }

        var numero = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(largeur, hauteur, numero).create())
        var c = page.canvas
        var y = 60f

        fun nouvellePage() {
            doc.finishPage(page)
            numero++
            page = doc.startPage(PdfDocument.PageInfo.Builder(largeur, hauteur, numero).create())
            c = page.canvas
            y = 50f
        }

        val date = dateLisible(etat.semaine)
        c.drawText("Inscrits pétanque", 40f, y, titre)
        y += 26f
        if (date.isNotEmpty()) {
            c.drawText("Semaine du $date", 40f, y, petit)
            y += 22f
        }
        val personnes = etat.inscrits.values.sumOf { 1 + it.invites }
        c.drawText("Total : $personnes personne(s), ${etat.inscrits.size} inscrit(s)", 40f, y, gras)
        y += 34f

        etat.inscrits.values.forEachIndexed { i, p ->
            if (y > hauteur - 60f) nouvellePage()
            val invites = if (p.invites > 0) "  (+${p.invites})" else ""
            c.drawText("${i + 1}. ${p.nom}$invites", 40f, y, normal)
            c.drawText(p.heure, 430f, y, petit)
            y += 22f
        }

        if (etat.annules.isNotEmpty()) {
            if (y > hauteur - 100f) nouvellePage()
            y += 18f
            c.drawText("Annulés", 40f, y, gras)
            y += 24f
            etat.annules.forEach { (nom, heure) ->
                if (y > hauteur - 60f) nouvellePage()
                c.drawText("• $nom ($heure)", 40f, y, normal)
                y += 22f
            }
        }

        doc.finishPage(page)
        val dossier = File(context.cacheDir, "pdf").apply { mkdirs() }
        val fichier = File(dossier, "Inscrits_petanque.pdf")
        FileOutputStream(fichier).use { doc.writeTo(it) }
        doc.close()
        return fichier
    }

    /** « 2026-12-14 » devient « 14/12/2026 » ; vide si la date n'est pas reconnue. */
    private fun dateLisible(iso: String): String = try {
        val lu = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).parse(iso)
        if (lu == null) "" else SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).format(lu)
    } catch (e: Exception) {
        ""
    }
}
