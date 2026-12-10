package fr.fh.copiloteci

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeanceViewModelTest {

    private val question = Question(
        id = "ACH-01",
        question = "Qui valide les engagements ?",
        attendu = "Seuil et délégation",
        relance = "Quel est le seuil ?",
        motsCles = listOf("seuil", "validation"),
        pieces = emptyList()
    )

    private fun trame(vararg questions: Question) = Trame(
        id = "test",
        nom = "Trame de test",
        version = "1",
        source = "test",
        dureeCibleMin = 45,
        participantsAttendus = emptyList(),
        sections = listOf(Section("Section", questions.toList()))
    )

    private fun vmPrete(): SeanceViewModel = SeanceViewModel().apply {
        demarrer(trame(question), "Dossier test", "Client")
        activerCapture(true)
    }

    @Test
    fun `une question sans objet n'est jamais rouverte par le moteur`() {
        val vm = vmPrete()
        vm.marquer(question.id, EtatQuestion.SANS_OBJET)

        vm.ajouterSegment("Client", "Le seuil de validation est fixé par le directeur", true)

        assertEquals(EtatQuestion.SANS_OBJET, vm.etats[question.id]?.statut)
    }

    @Test
    fun `une question repondue n'est jamais degradee par le moteur`() {
        val vm = vmPrete()
        vm.marquer(question.id, EtatQuestion.REPONDUE)

        vm.ajouterSegment("Client", "Le seuil de validation est fixé par le directeur", true)

        assertEquals(EtatQuestion.REPONDUE, vm.etats[question.id]?.statut)
    }

    @Test
    fun `une question ouverte passe en evoquee quand deux mots-cles sont entendus`() {
        val vm = vmPrete()

        vm.ajouterSegment("Client", "Le seuil de validation est fixé par le directeur", false)

        assertEquals(EtatQuestion.EVOQUEE, vm.etats[question.id]?.statut)
    }

    @Test
    fun `suspendre arrete le chronometre et reprendre le relance`() {
        val vm = vmPrete()
        vm.tic()
        assertEquals(1, vm.secondes)

        vm.suspendre()
        vm.tic()
        assertEquals(1, vm.secondes)
        assertEquals(false, vm.enregistrement)

        vm.reprendre()
        vm.tic()
        assertEquals(2, vm.secondes)
        assertTrue(vm.enregistrement)
    }
}
