package fr.fh.copiloteci

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Journal de séance : fichier JSON Lines écrit au fil de l'eau dans le stockage
 * privé, une ligne par événement. Il permet de reprendre une séance interrompue
 * (crash, batterie vide) et alimente l'historique des séances de l'accueil.
 */
class Journal private constructor(private val fichier: File) {

    private fun ecrire(remplir: JSONObject.() -> Unit) {
        runCatching {
            val o = JSONObject()
            o.remplir()
            fichier.appendText(o.toString() + "\n", Charsets.UTF_8)
        }
    }

    fun debut(trameId: String, dossier: String, participants: String) = ecrire {
        put("t", "debut"); put("trame", trameId); put("dossier", dossier)
        put("participants", participants); put("quand", System.currentTimeMillis())
    }

    fun segment(s: Segment, secondes: Int) = ecrire {
        put("t", "seg"); put("qui", s.intervenant); put("texte", s.texte)
        put("h", s.horodatage); put("s", secondes)
    }

    fun etat(id: String, e: Etat, secondes: Int) = ecrire {
        put("t", "etat"); put("id", id); put("statut", e.statut.name); put("s", secondes)
        e.citation?.let { c ->
            put("extrait", c.extrait); put("h", c.horodatage)
            put("conf", c.confiance); put("origine", c.origine)
        }
    }

    fun note(id: String, texte: String, secondes: Int) = ecrire {
        put("t", "note"); put("id", id); put("texte", texte); put("s", secondes)
    }

    fun action(a: ActionSuivre, secondes: Int) = ecrire {
        put("t", "action"); put("intitule", a.intitule); put("question", a.questionId)
        put("responsable", a.responsable); put("echeance", a.echeance); put("s", secondes)
    }

    fun audio(chemin: String, secondes: Int) = ecrire {
        put("t", "audio"); put("chemin", chemin); put("s", secondes)
    }

    fun tic(secondes: Int) = ecrire { put("t", "tic"); put("s", secondes) }

    fun cloture(secondes: Int) = ecrire { put("t", "cloture"); put("s", secondes) }

    fun reouverture(secondes: Int) = ecrire { put("t", "reouverture"); put("s", secondes) }

    /** Contenu d'un journal relu, prêt à être rechargé dans le ViewModel. */
    data class Seance(
        val fichier: File,
        val trameId: String,
        val dossier: String,
        val participants: String,
        val quandMs: Long,
        val secondes: Int,
        val segments: List<Segment>,
        val etats: Map<String, Etat>,
        val actions: List<ActionSuivre>,
        val audios: List<String>,
        val cloturee: Boolean
    )

    companion object {
        private const val EN_COURS = "journal-en-cours.jsonl"

        private fun repertoire(context: Context) =
            File(context.filesDir, "seances").apply { mkdirs() }

        /** Journal de la séance interrompue, s'il existe. */
        fun enCours(context: Context): File? =
            File(repertoire(context), EN_COURS).takeIf { it.exists() && it.length() > 0 }

        /** Ouvre un journal neuf ; l'éventuel journal en cours est archivé d'abord. */
        fun ouvrir(context: Context): Journal {
            archiver(context)
            return Journal(File(repertoire(context), EN_COURS))
        }

        /** Rouvre le journal en cours pour poursuivre une séance reprise. */
        fun rouvrir(context: Context): Journal =
            Journal(File(repertoire(context), EN_COURS))

        /** Range le journal en cours dans l'historique. */
        fun archiver(context: Context) {
            val f = enCours(context) ?: return
            val horodate = SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.FRANCE).format(Date())
            f.renameTo(File(repertoire(context), "journal-$horodate.jsonl"))
        }

        /** Journaux archivés, le plus récent d'abord. */
        fun historique(context: Context): List<File> =
            repertoire(context)
                .listFiles { f -> f.name.startsWith("journal-") && f.name != EN_COURS }
                ?.sortedByDescending { it.name } ?: emptyList()

        /** Relit un journal ligne à ligne ; les lignes illisibles sont ignorées. */
        fun lire(fichier: File): Seance? {
            if (!fichier.exists()) return null
            var trameId = ""
            var dossier = ""
            var participants = ""
            var quand = 0L
            var secondes = 0
            var cloturee = false
            val segments = mutableListOf<Segment>()
            val etats = mutableMapOf<String, Etat>()
            val actions = mutableListOf<ActionSuivre>()
            val audios = mutableListOf<String>()
            runCatching { fichier.readLines(Charsets.UTF_8) }.getOrDefault(emptyList()).forEach { ligne ->
                val o = runCatching { JSONObject(ligne) }.getOrNull() ?: return@forEach
                secondes = maxOf(secondes, o.optInt("s", 0))
                when (o.optString("t")) {
                    "debut" -> {
                        trameId = o.optString("trame")
                        dossier = o.optString("dossier")
                        participants = o.optString("participants")
                        quand = o.optLong("quand")
                    }
                    "seg" -> segments += Segment(o.optString("qui"), o.optString("texte"), o.optString("h"))
                    "etat" -> {
                        val id = o.optString("id")
                        val statut = runCatching { EtatQuestion.valueOf(o.optString("statut")) }
                            .getOrDefault(EtatQuestion.A_POSER)
                        val citation = if (o.has("extrait"))
                            Citation(o.optString("extrait"), o.optString("h"), o.optInt("conf"), o.optString("origine"))
                        else null
                        etats[id] = Etat(statut, citation, etats[id]?.note ?: "")
                    }
                    "note" -> {
                        val id = o.optString("id")
                        etats[id] = (etats[id] ?: Etat()).copy(note = o.optString("texte"))
                    }
                    "action" -> actions += ActionSuivre(
                        o.optString("intitule"), o.optString("question"),
                        o.optString("responsable"), o.optString("echeance")
                    )
                    "audio" -> audios += o.optString("chemin")
                    "cloture" -> cloturee = true
                    "reouverture" -> cloturee = false
                }
            }
            if (trameId.isBlank()) return null
            return Seance(fichier, trameId, dossier, participants, quand, secondes,
                segments, etats, actions, audios, cloturee)
        }

        /** Supprime un journal archivé et les audios qu'il référence. */
        fun supprimer(fichier: File) {
            lire(fichier)?.audios?.forEach { runCatching { File(it).delete() } }
            fichier.delete()
        }
    }
}
