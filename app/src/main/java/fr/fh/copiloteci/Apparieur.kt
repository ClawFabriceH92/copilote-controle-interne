package fr.fh.copiloteci

import java.text.Normalizer

/**
 * Appariement question ↔ conversation, niveau 1 : mots-clés.
 *
 * Le texte est découpé en mots normalisés (accents, casse, ponctuation) et chaque
 * mot d'un mot-clé matche par préfixe de mot : « délégation » reconnaît
 * « délégations », mais « à jour » ne matche plus « ajourné ».
 * L'évaluation porte sur le segment courant, complété d'une fenêtre des derniers
 * segments (une réponse suit souvent la question) : il faut toutefois au moins un
 * indice dans le segment courant pour déclencher.
 * Règle : 1 mot-clé = indice faible, 2 mots-clés distincts = question « évoquée »
 * (l'état « répondue » reste une décision du collaborateur).
 */
object Apparieur {

    const val SEUIL_EVOQUEE = 2
    const val TAILLE_FENETRE = 3

    /** Découpe en mots normalisés : minuscules, sans accents ni ponctuation. */
    fun mots(texte: String): List<String> =
        Normalizer.normalize(texte, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotEmpty() }

    /** Le mot-clé (un ou plusieurs mots) est-il présent, chaque mot par préfixe ? */
    fun contient(motsSegment: List<String>, motCle: String): Boolean {
        val cle = mots(motCle)
        if (cle.isEmpty() || cle.sumOf { it.length } < 3) return false
        for (depart in 0..motsSegment.size - cle.size) {
            if (cle.indices.all { motsSegment[depart + it].startsWith(cle[it]) }) return true
        }
        return false
    }

    /** Mots-clés de la question retrouvés dans le texte, dédupliqués. */
    fun indices(motsSegment: List<String>, question: Question): List<String> =
        question.motsCles.filter { contient(motsSegment, it) }.distinct()

    /** Confiance affichée (indicative), entre 0 et 99 %. */
    fun confiance(trouves: Int, nbMotsCles: Int, longueurSegment: Int): Int {
        if (nbMotsCles == 0) return 0
        val couverture = trouves.toDouble() / nbMotsCles.toDouble()
        val base = 40 + (couverture * 55).toInt()
        val bonus = if (longueurSegment in 30..400) 5 else 0
        return (base + bonus).coerceIn(0, 99)
    }

    data class Resultat(
        val questionId: String,
        val extrait: String,
        val trouves: List<String>,
        val score: Int,
        val confiance: Int
    )

    /**
     * Questions atteignant le seuil pour un segment donné, la plus forte d'abord.
     * [contexte] : derniers segments finaux, dont les indices comptent à condition
     * qu'au moins un indice figure dans le segment courant.
     */
    fun evaluer(
        segment: String,
        questions: List<Question>,
        contexte: List<String> = emptyList(),
        seuil: Int = SEUIL_EVOQUEE,
        limite: Int = 3
    ): List<Resultat> {
        val motsSegment = mots(segment)
        val longueur = motsSegment.sumOf { it.length }
        if (longueur < 8) return emptyList()
        val motsContexte = contexte.takeLast(TAILLE_FENETRE).map { mots(it) }
        return questions
            .mapNotNull { q ->
                val dansSegment = indices(motsSegment, q)
                if (dansSegment.isEmpty()) return@mapNotNull null
                val trouves = (dansSegment + motsContexte.flatMap { indices(it, q) }).distinct()
                if (trouves.size < seuil) null
                else Resultat(
                    questionId = q.id,
                    extrait = segment.trim(),
                    trouves = trouves,
                    score = trouves.size,
                    confiance = confiance(trouves.size, q.motsCles.size, longueur)
                )
            }
            .sortedByDescending { it.score }
            .take(limite)
    }
}
