package fr.fh.copiloteci

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApparieurTest {

    private val question = Question(
        id = "ORG-01",
        question = "Qui valide les engagements ?",
        attendu = "",
        relance = "",
        motsCles = listOf("engagement", "validation", "seuil"),
        pieces = emptyList()
    )

    @Test
    fun `la normalisation retire accents casse et ponctuation`() {
        assertEquals("elevedejavu", Apparieur.normaliser("Élève, déjà-vu !"))
    }

    @Test
    fun `un seul mot-cle ne suffit pas a evoquer une question`() {
        val resultats = Apparieur.evaluer("les engagements courants sont suivis", listOf(question))
        assertTrue(resultats.isEmpty())
    }

    @Test
    fun `deux mots-cles suffisent et la confiance reste informative`() {
        val resultats = Apparieur.evaluer(
            "le seuil de validation est fixé à cinq mille euros",
            listOf(question)
        )
        assertEquals(1, resultats.size)
        assertEquals(listOf("seuil", "validation"), resultats.first().trouves.sorted())
        assertTrue(resultats.first().confiance in 0..99)
    }
}
