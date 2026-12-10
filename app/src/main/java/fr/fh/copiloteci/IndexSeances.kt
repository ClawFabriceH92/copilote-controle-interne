package fr.fh.copiloteci

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Index local des séances : trace quel fichier audio a été conservé pour quel dossier,
 * et quel compte rendu en a été produit. Fichier JSON Lines dans le stockage privé.
 *
 * Aucune donnée ne sort de l'appareil ; l'index sert de table de séances minimale
 * (l'historique complet reste prévu en v1.3).
 */
object IndexSeances {

    private const val FICHIER = "index.jsonl"

    fun enregistrerAudio(context: Context, dossier: String, audio: File?) {
        if (audio == null || !audio.exists()) return
        ecrire(context, dossier, audio, null)
    }

    fun enregistrerRapport(context: Context, dossier: String, audio: File?, rapport: File?) {
        if (rapport == null) return
        ecrire(context, dossier, audio?.takeIf { it.exists() }, rapport)
    }

    @Synchronized
    private fun ecrire(context: Context, dossier: String, audio: File?, rapport: File?) {
        val ligne = JSONObject().apply {
            put("dateMs", System.currentTimeMillis())
            put("date", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.FRANCE).format(Date()))
            put("dossier", dossier.trim())
            audio?.let {
                put("audio", it.name)
                put("audioOctets", it.length())
            }
            rapport?.let {
                put("rapport", it.name)
            }
        }
        val repertoire = File(context.filesDir, "seances").apply { mkdirs() }
        File(repertoire, FICHIER).appendText(ligne.toString() + "\n", Charsets.UTF_8)
    }

    /** Retire de l'index les séances antérieures à [limiteMs]. */
    @Synchronized
    fun purger(context: Context, limiteMs: Long) {
        val fichier = File(File(context.filesDir, "seances"), FICHIER)
        if (!fichier.exists()) return
        val conservees = fichier.readLines(Charsets.UTF_8).filter { ligne ->
            val date = runCatching { JSONObject(ligne).optLong("dateMs", 0L) }.getOrDefault(0L)
            date >= limiteMs
        }
        if (conservees.isEmpty()) fichier.delete()
        else fichier.writeText(conservees.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
    }
}
