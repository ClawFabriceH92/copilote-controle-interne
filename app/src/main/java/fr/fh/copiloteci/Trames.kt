package fr.fh.copiloteci

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Chargement des trames : fichiers .json embarqués dans assets/trames (générés
 * depuis les YAML du dépôt), complétés des trames importées par le cabinet dans
 * le stockage privé. Une trame importée remplace la trame embarquée de même id.
 */
object Trames {

    fun lister(context: Context): List<Trame> {
        val embarquees = context.assets.list("trames")?.filter { it.endsWith(".json") }?.sorted()
            ?.mapNotNull { nom -> runCatching { lire(context, nom) }.getOrNull() }
            ?: emptyList()
        val importees = fichiersImportes(context).mapNotNull { f ->
            runCatching { depuisJson(JSONObject(f.readText(Charsets.UTF_8))) }.getOrNull()
        }
        val parId = LinkedHashMap<String, Trame>()
        embarquees.forEach { parId[it.id] = it }
        importees.forEach { parId[it.id] = it }
        return parId.values.toList()
    }

    fun lire(context: Context, fichier: String): Trame {
        val json = context.assets.open("trames/$fichier").bufferedReader().use { it.readText() }
        return depuisJson(JSONObject(json))
    }

    /**
     * Importe une trame JSON choisie par le collaborateur (même format que les
     * fichiers générés par tools/export_trames.py). La trame est validée puis
     * copiée dans le stockage privé, sans republier l'application.
     */
    fun importer(context: Context, uri: Uri): Result<Trame> = runCatching {
        val texte = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("fichier illisible")
        val trame = depuisJson(JSONObject(texte))
        require(trame.id.isNotBlank()) { "champ « id » manquant" }
        require(trame.nom.isNotBlank()) { "champ « nom » manquant" }
        require(trame.nbQuestions > 0) { "aucune question dans le fichier" }
        require(trame.questions.map { it.id }.distinct().size == trame.nbQuestions) {
            "identifiants de questions en double"
        }
        File(repertoireImports(context), "${trame.id}.json").writeText(texte, Charsets.UTF_8)
        trame
    }

    /** La trame vient-elle d'un import (et non des assets) ? */
    fun estImportee(context: Context, id: String): Boolean =
        File(repertoireImports(context), "$id.json").exists()

    /** Retire une trame importée ; la trame embarquée de même id réapparaît le cas échéant. */
    fun supprimerImport(context: Context, id: String): Boolean =
        File(repertoireImports(context), "$id.json").delete()

    private fun repertoireImports(context: Context): File =
        File(context.filesDir, "trames").apply { mkdirs() }

    private fun fichiersImportes(context: Context): List<File> =
        repertoireImports(context).listFiles { f -> f.extension == "json" }
            ?.sortedBy { it.name } ?: emptyList()

    fun depuisJson(o: JSONObject): Trame {
        val sections = mutableListOf<Section>()
        val sectionsJson: JSONArray = o.optJSONArray("sections") ?: JSONArray()
        for (i in 0 until sectionsJson.length()) {
            val s = sectionsJson.getJSONObject(i)
            val questions = mutableListOf<Question>()
            val questionsJson: JSONArray = s.optJSONArray("questions") ?: JSONArray()
            for (j in 0 until questionsJson.length()) {
                val q = questionsJson.getJSONObject(j)
                questions += Question(
                    id = q.optString("id"),
                    question = q.optString("question"),
                    attendu = q.optString("attendu"),
                    relance = q.optString("relance"),
                    motsCles = q.optJSONArray("motsCles").toStringList(),
                    pieces = q.optJSONArray("pieces").toStringList()
                )
            }
            sections += Section(s.optString("titre"), questions)
        }
        return Trame(
            id = o.optString("id"),
            nom = o.optString("nom"),
            version = o.optString("version"),
            source = o.optString("source"),
            dureeCibleMin = o.optInt("dureeCibleMin", 45),
            participantsAttendus = o.optJSONArray("participantsAttendus").toStringList(),
            sections = sections
        )
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).map { optString(it) }.filter { it.isNotBlank() }
    }
}
