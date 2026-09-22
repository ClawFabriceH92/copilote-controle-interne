package fr.fh.copiloteci

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApparieurTest {

    private fun question(vararg motsCles: String) = Question(
        id = "Q-01", question = "", attendu = "", relance = "",
        motsCles = motsCles.toList(), pieces = emptyList()
    )

    @Test
    fun `un mot-cle matche au singulier comme au pluriel`() {
        val mots = Apparieur.mots("la matrice des délégations est à jour")
        assertTrue(Apparieur.contient(mots, "délégation"))
        assertTrue(Apparieur.contient(mots, "matrice"))
        assertTrue(Apparieur.contient(mots, "à jour"))
    }

    @Test
    fun `le prefixe respecte la frontiere de mot`() {
        val mots = Apparieur.mots("la réunion a été ajournée hier")
        assertFalse(Apparieur.contient(mots, "à jour"))
        assertFalse(Apparieur.contient(mots, "jour"))
    }

    @Test
    fun `un mot-cle compose matche meme au pluriel`() {
        val mots = Apparieur.mots("les bons de commande sont signés par le gérant")
        assertTrue(Apparieur.contient(mots, "bon de commande"))
    }

    @Test
    fun `deux indices dans le segment declenchent evoquee`() {
        val q = question("seuil", "validation", "engagement")
        val resultats = Apparieur.evaluer("le seuil de validation est fixé à mille euros", listOf(q))
        assertEquals(1, resultats.size)
        assertEquals("Q-01", resultats.first().questionId)
        assertEquals(2, resultats.first().score)
    }

    @Test
    fun `un seul indice ne suffit pas au seuil par defaut`() {
        val q = question("seuil", "validation")
        assertTrue(Apparieur.evaluer("le seuil est de mille euros", listOf(q)).isEmpty())
    }

    @Test
    fun `la fenetre de contexte complete le segment courant`() {
        val q = question("seuil", "validation")
        val resultats = Apparieur.evaluer(
            segment = "il est fixé à mille euros pour la validation",
            questions = listOf(q),
            contexte = listOf("quel est le seuil exactement ?")
        )
        assertEquals(1, resultats.size)
    }

    @Test
    fun `le contexte seul ne declenche rien`() {
        val q = question("seuil", "validation")
        val resultats = Apparieur.evaluer(
            segment = "nous verrons cela demain matin",
            questions = listOf(q),
            contexte = listOf("le seuil de validation est de mille euros")
        )
        assertTrue(resultats.isEmpty())
    }

    @Test
    fun `le seuil est reglable a un mot-cle`() {
        val q = question("rapprochement bancaire", "relevé")
        val resultats = Apparieur.evaluer("le rapprochement bancaire est fait chaque mois", listOf(q), seuil = 1)
        assertEquals(1, resultats.size)
    }

    @Test
    fun `un segment trop court est ignore`() {
        val q = question("seuil", "validation")
        assertTrue(Apparieur.evaluer("oui", listOf(q), seuil = 1).isEmpty())
    }
}
