package fr.fh.copiloteci

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel

/** État d'une séance : questionnaire, réponses, transcription, chrono, journal. */
class SeanceViewModel(application: Application) : AndroidViewModel(application) {

    var trame by mutableStateOf<Trame?>(null)
        private set
    var dossier by mutableStateOf("")
        private set
    var participants by mutableStateOf("")
        private set

    val etats = mutableStateMapOf<String, Etat>()
    val segments = mutableStateListOf<Segment>()
    val actions = mutableStateListOf<ActionSuivre>()

    /** Fichiers audio de la séance (un par démarrage de capture). */
    val audios = mutableStateListOf<String>()

    /** Segment en cours de dictée (résultat partiel), remplacé au fil de l'eau. */
    var segmentEnCours by mutableStateOf<String?>(null)
        private set

    /** Dernier passage automatique en « évoquée », à signaler (snackbar + annulation). */
    data class Detection(val numero: Int, val questionId: String, val extrait: String)
    var detection by mutableStateOf<Detection?>(null)
        private set

    var secondes by mutableIntStateOf(0)
        private set
    var enregistrement by mutableStateOf(false)
        private set
    var transcriptionActive by mutableStateOf(false)
        private set

    /** Séance rechargée depuis l'historique : consultation, pas de reprise. */
    var modeArchive by mutableStateOf(false)
        private set

    private var journal: Journal? = null
    private var numeroDetection = 0
    private var dernierTicJournalise = 0
    private val sautees = mutableStateListOf<String>()
    private var derniereSection: String? = null

    fun demarrer(nouvelle: Trame, dossierClient: String, participantsSaisis: String) {
        reinitialiser()
        trame = nouvelle
        dossier = dossierClient
        participants = participantsSaisis
        nouvelle.questions.forEach { etats[it.id] = Etat() }
        enregistrement = true
        journal = Journal.ouvrir(getApplication()).also {
            it.debut(nouvelle.id, dossierClient, participantsSaisis)
        }
    }

    /** Recharge l'état depuis un journal : reprise après interruption, ou historique. */
    fun restaurer(trameReprise: Trame, seance: Journal.Seance, archive: Boolean) {
        reinitialiser()
        trame = trameReprise
        dossier = seance.dossier
        participants = seance.participants
        trameReprise.questions.forEach { etats[it.id] = Etat() }
        seance.etats.forEach { (id, e) -> if (etats.containsKey(id)) etats[id] = e }
        segments.addAll(seance.segments)
        actions.addAll(seance.actions)
        audios.addAll(seance.audios)
        secondes = seance.secondes
        dernierTicJournalise = seance.secondes
        modeArchive = archive
        if (!archive) {
            journal = Journal.rouvrir(getApplication())
            enregistrement = !seance.cloturee
        }
    }

    /** Retour en séance depuis la revue, après un « Terminer » prématuré. */
    fun rouvrir() {
        if (modeArchive) return
        enregistrement = true
        journal?.reouverture(secondes)
    }

    fun basculerEnregistrement() {
        enregistrement = !enregistrement
    }

    fun activerTranscription(active: Boolean) {
        transcriptionActive = active
    }

    fun tic() {
        if (!enregistrement) return
        secondes += 1
        if (secondes - dernierTicJournalise >= 30) {
            dernierTicJournalise = secondes
            journal?.tic(secondes)
        }
    }

    fun horodatage(): String {
        val h = secondes / 3600
        val m = (secondes % 3600) / 60
        val s = secondes % 60
        return "%02d:%02d:%02d".format(h, m, s)
    }

    /**
     * Enregistre un segment de conversation et met à jour les questions évoquées.
     * Un résultat partiel ([final] = false) remplace le segment en cours au lieu
     * de s'ajouter à la transcription ; seul le résultat final est consigné.
     */
    fun ajouterSegment(intervenant: String, texte: String, final: Boolean) {
        val propre = texte.trim()
        if (propre.length < 3) return
        if (final) {
            segmentEnCours = null
            val segment = Segment(intervenant.ifBlank { "Intervenant" }, propre, horodatage())
            segments += segment
            journal?.segment(segment, secondes)
        } else {
            segmentEnCours = propre
        }
        val questions = trame?.questions ?: return
        val aEvaluer = questions.filter {
            val statut = etats[it.id]?.statut ?: EtatQuestion.A_POSER
            statut == EtatQuestion.A_POSER || statut == EtatQuestion.EVOQUEE
        }
        val precedents = (if (final) segments.dropLast(1) else segments)
            .takeLast(Apparieur.TAILLE_FENETRE).map { it.texte }
        val seuil = Reglages.seuilEvoquee(getApplication())
        val resultats = Apparieur.evaluer(propre, aEvaluer, precedents, seuil)
        resultats.forEach { r ->
            val etat = etats[r.questionId] ?: Etat()
            if (etat.statut == EtatQuestion.REPONDUE) return@forEach
            if (etat.statut == EtatQuestion.A_POSER) {
                numeroDetection += 1
                detection = Detection(numeroDetection, r.questionId, r.extrait)
            }
            val nouveau = etat.copy(
                statut = EtatQuestion.EVOQUEE,
                citation = Citation(r.extrait, horodatage(), r.confiance, "auto")
            )
            etats[r.questionId] = nouveau
            if (final) journal?.etat(r.questionId, nouveau, secondes)
        }
    }

    fun marquer(id: String, statut: EtatQuestion) {
        val etat = etats[id] ?: Etat()
        val nouveau = if (statut == EtatQuestion.A_POSER) Etat(note = etat.note)
        else etat.copy(
            statut = statut,
            citation = etat.citation ?: Citation(
                extrait = "coché par le collaborateur",
                horodatage = horodatage(),
                confiance = 100,
                origine = "manuel"
            )
        )
        etats[id] = nouveau
        derniereSection = trame?.sections?.firstOrNull { s -> s.questions.any { it.id == id } }?.titre
        sautees.remove(id)
        journal?.etat(id, nouveau, secondes)
    }

    fun noter(id: String, texte: String) {
        val etat = etats[id] ?: Etat()
        etats[id] = etat.copy(note = texte)
        journal?.note(id, texte, secondes)
    }

    fun ajouterAction(intitule: String, questionId: String, responsable: String = "", echeance: String = "") {
        if (intitule.isBlank()) return
        val action = ActionSuivre(intitule.trim(), questionId, responsable.trim(), echeance.trim())
        actions += action
        journal?.action(action, secondes)
    }

    fun journaliserAudio(chemin: String) {
        audios += chemin
        journal?.audio(chemin, secondes)
    }

    /** Fin de séance : arrêt du chrono, journal marqué clôturé (reprise encore possible). */
    fun cloturer() {
        enregistrement = false
        transcriptionActive = false
        segmentEnCours = null
        journal?.cloture(secondes)
    }

    /** Fin réelle : le journal rejoint l'historique. */
    fun archiverJournal() {
        journal = null
        if (!modeArchive) Journal.archiver(getApplication())
    }

    /** Écarte la suggestion courante ; on n'y reviendra qu'après épuisement des autres. */
    fun passerSuggestion() {
        val courante = questionSuggeree() ?: return
        sautees += courante.id
        if (candidatesSuggestion().all { it.id in sautees }) sautees.clear()
    }

    /**
     * Question à mettre sous les yeux : les « évoquées » d'abord (relance à poser),
     * puis les « à poser », en privilégiant la section de la dernière question touchée.
     */
    fun questionSuggeree(): Question? {
        val candidates = candidatesSuggestion()
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { it.id !in sautees } ?: candidates.first()
    }

    private fun candidatesSuggestion(): List<Question> {
        val t = trame ?: return emptyList()
        val sections = derniereSection?.let { titre ->
            val i = t.sections.indexOfFirst { it.titre == titre }
            if (i >= 0) t.sections.drop(i) + t.sections.take(i) else t.sections
        } ?: t.sections
        val questions = sections.flatMap { it.questions }
        return questions.filter { etats[it.id]?.statut == EtatQuestion.EVOQUEE } +
            questions.filter { (etats[it.id]?.statut ?: EtatQuestion.A_POSER) == EtatQuestion.A_POSER }
    }

    fun traitees(): Int = etats.count { it.value.statut == EtatQuestion.REPONDUE || it.value.statut == EtatQuestion.SANS_OBJET }

    fun total(): Int = trame?.nbQuestions ?: 0

    fun resteAPoser(): List<Question> =
        (trame?.questions ?: emptyList()).filter { etats[it.id]?.statut == EtatQuestion.A_POSER }

    fun ecarts(): List<Question> =
        (trame?.questions ?: emptyList()).filter { etats[it.id]?.statut == EtatQuestion.EVOQUEE }

    fun progression(): Float {
        val total = total()
        return if (total == 0) 0f else traitees().toFloat() / total.toFloat()
    }

    fun reinitialiser() {
        trame = null
        dossier = ""
        participants = ""
        etats.clear()
        segments.clear()
        actions.clear()
        audios.clear()
        segmentEnCours = null
        detection = null
        secondes = 0
        enregistrement = false
        transcriptionActive = false
        modeArchive = false
        journal = null
        numeroDetection = 0
        dernierTicJournalise = 0
        sautees.clear()
        derniereSection = null
    }
}
