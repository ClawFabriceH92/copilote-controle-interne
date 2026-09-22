package fr.fh.copiloteci

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Une entrée de la liste des questions : en-tête de section repliable, ou question. */
private sealed interface Element {
    data class Entete(val section: Section, val repliee: Boolean, val faites: Int) : Element
    data class Ligne(val question: Question) : Element
}

private fun construireElements(
    trame: Trame,
    etats: Map<String, Etat>,
    filtre: EtatQuestion?,
    repliees: Map<String, Boolean>
): List<Element> {
    val elements = mutableListOf<Element>()
    trame.sections.forEach { section ->
        val visibles = section.questions.filter {
            filtre == null || (etats[it.id]?.statut ?: EtatQuestion.A_POSER) == filtre
        }
        if (filtre != null && visibles.isEmpty()) return@forEach
        val faites = section.questions.count {
            val s = etats[it.id]?.statut
            s == EtatQuestion.REPONDUE || s == EtatQuestion.SANS_OBJET
        }
        val repliee = filtre == null && (repliees[section.titre] ?: false)
        elements += Element.Entete(section, repliee, faites)
        if (!repliee) visibles.forEach { elements += Element.Ligne(it) }
    }
    return elements
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EcranSeance(
    vm: SeanceViewModel,
    transcriptionDisponible: Boolean,
    erreurTranscription: String,
    onBasculerMicro: () -> Unit,
    onBasculerPause: () -> Unit,
    onSegmentManuel: (String) -> Unit,
    onTerminer: () -> Unit
) {
    val trame = vm.trame ?: return
    var onglet by remember { mutableIntStateOf(0) }
    var filtre by remember { mutableStateOf<EtatQuestion?>(null) }
    val repliees = remember { mutableStateMapOf<String, Boolean>() }
    var noteOuverte by remember { mutableStateOf<String?>(null) }
    var actionOuverte by remember { mutableStateOf<Question?>(null) }
    val etatListe = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val portee = rememberCoroutineScope()
    val haptique = LocalHapticFeedback.current

    val elements = construireElements(trame, vm.etats, filtre, repliees)

    /** Amène la question sous les yeux : filtre levé, section dépliée, défilement. */
    fun defilerVers(id: String) {
        filtre = null
        trame.sections.firstOrNull { s -> s.questions.any { it.id == id } }
            ?.let { repliees[it.titre] = false }
        onglet = 0
        portee.launch {
            val cibles = construireElements(trame, vm.etats, null, repliees)
            val index = cibles.indexOfFirst { it is Element.Ligne && it.question.id == id }
            if (index >= 0) etatListe.animateScrollToItem(index)
        }
    }

    LaunchedEffect(vm.detection?.numero) {
        val d = vm.detection ?: return@LaunchedEffect
        haptique.performHapticFeedback(HapticFeedbackType.LongPress)
        val extrait = if (d.extrait.length > 60) d.extrait.take(60) + "…" else d.extrait
        val resultat = snackbar.showSnackbar(
            message = "${d.questionId} évoquée — « $extrait »",
            actionLabel = "Annuler",
            duration = SnackbarDuration.Short
        )
        if (resultat == SnackbarResult.ActionPerformed) vm.marquer(d.questionId, EtatQuestion.A_POSER)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            vm.dossier.ifBlank { "Séance" },
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "${trame.nom} · ${Rapport.formatDuree(vm.secondes)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onBasculerMicro, enabled = transcriptionDisponible && vm.enregistrement) {
                        Icon(
                            if (vm.transcriptionActive) Icons.Filled.Mic else Icons.Filled.MicOff,
                            contentDescription = if (vm.transcriptionActive) "Couper la transcription" else "Activer la transcription",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = onBasculerPause) {
                        Icon(
                            if (vm.enregistrement) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (vm.enregistrement) "Mettre en pause" else "Reprendre",
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${vm.resteAPoser().size} questions restantes",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "${vm.traitees()} / ${vm.total()} traitées · ${vm.ecarts().size} à creuser",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(onClick = onTerminer) { Text("Terminer") }
                }
            }
        }
    ) { marge ->
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .padding(marge)
        ) {
            val deuxVolets = maxWidth >= 840.dp
            Column(Modifier.fillMaxSize()) {
                BandeauEtat(vm, transcriptionDisponible, erreurTranscription)
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { vm.progression() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    CarteSuggestion(
                        vm = vm,
                        surOuvrir = { defilerVers(it) },
                        surAction = { actionOuverte = it }
                    )
                }

                if (deuxVolets) {
                    Row(Modifier.fillMaxSize()) {
                        Column(Modifier.weight(1f)) {
                            BarreFiltres(vm, filtre) { filtre = it }
                            ListeQuestions(
                                modifier = Modifier.weight(1f),
                                etatListe = etatListe,
                                elements = elements,
                                etats = vm.etats,
                                surReplier = { titre -> repliees[titre] = !(repliees[titre] ?: false) },
                                surMarquer = { id, statut -> vm.marquer(id, statut) },
                                surNoter = { noteOuverte = it },
                                surAction = { actionOuverte = it }
                            )
                        }
                        VerticalDivider()
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Transcription (${vm.segments.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
                            )
                            VoletTranscription(
                                modifier = Modifier.weight(1f),
                                vm = vm,
                                transcriptionDisponible = transcriptionDisponible,
                                onSegmentManuel = onSegmentManuel
                            )
                        }
                    }
                } else {
                    TabRow(selectedTabIndex = onglet) {
                        Tab(selected = onglet == 0, onClick = { onglet = 0 }, text = { Text("Questions") })
                        Tab(
                            selected = onglet == 1,
                            onClick = { onglet = 1 },
                            text = { Text("Transcription (${vm.segments.size})") }
                        )
                    }
                    if (onglet == 0) {
                        BarreFiltres(vm, filtre) { filtre = it }
                        ListeQuestions(
                            modifier = Modifier.weight(1f),
                            etatListe = etatListe,
                            elements = elements,
                            etats = vm.etats,
                            surReplier = { titre -> repliees[titre] = !(repliees[titre] ?: false) },
                            surMarquer = { id, statut -> vm.marquer(id, statut) },
                            surNoter = { noteOuverte = it },
                            surAction = { actionOuverte = it }
                        )
                    } else {
                        VoletTranscription(
                            modifier = Modifier.weight(1f),
                            vm = vm,
                            transcriptionDisponible = transcriptionDisponible,
                            onSegmentManuel = onSegmentManuel
                        )
                    }
                }
            }
        }
    }

    noteOuverte?.let { id ->
        val etat = vm.etats[id] ?: Etat()
        var texte by remember(id) { mutableStateOf(etat.note) }
        AlertDialog(
            onDismissRequest = { noteOuverte = null },
            title = { Text("Note — $id") },
            text = {
                OutlinedTextField(
                    value = texte,
                    onValueChange = { texte = it },
                    label = { Text("Observation du collaborateur") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.noter(id, texte)
                    noteOuverte = null
                }) { Text("Enregistrer") }
            },
            dismissButton = { TextButton(onClick = { noteOuverte = null }) { Text("Annuler") } }
        )
    }

    actionOuverte?.let { question ->
        var texte by remember(question.id) { mutableStateOf("") }
        var responsable by remember(question.id) { mutableStateOf("") }
        var echeance by remember(question.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { actionOuverte = null },
            title = { Text("Action à suivre") },
            text = {
                Column {
                    Text(
                        question.question,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = texte,
                        onValueChange = { texte = it },
                        label = { Text("Ce qu'il faut faire") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = responsable,
                        onValueChange = { responsable = it },
                        label = { Text("Qui (responsable)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = echeance,
                        onValueChange = { echeance = it },
                        label = { Text("Pour quand (échéance)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.ajouterAction(texte, question.id, responsable, echeance)
                    actionOuverte = null
                }) { Text("Ajouter") }
            },
            dismissButton = { TextButton(onClick = { actionOuverte = null }) { Text("Annuler") } }
        )
    }
}

/** Bandeau d'état permanent : pause, erreur de transcription, écoute en cours. */
@Composable
private fun BandeauEtat(vm: SeanceViewModel, transcriptionDisponible: Boolean, erreur: String) {
    val (fond, couleur, texte) = when {
        !vm.enregistrement ->
            Triple(Charte.ambreFond, Charte.ambre, "EN PAUSE — audio, transcription et chrono suspendus")
        erreur.isNotBlank() ->
            Triple(Charte.terracottaClair, Charte.terracotta, "Transcription : $erreur")
        !transcriptionDisponible ->
            Triple(Charte.ambreFond, Charte.ambre, "Transcription vocale indisponible — saisir les échanges à la main")
        vm.transcriptionActive ->
            Triple(Charte.vertFond, Charte.vert, "À l'écoute — cochage automatique actif")
        else ->
            Triple(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurfaceVariant,
                "Micro coupé — cochage manuel uniquement"
            )
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(fond)
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Text(texte, style = MaterialTheme.typography.labelMedium, color = couleur, fontWeight = FontWeight.Medium)
    }
}

/** Carte de la question suggérée ; un tap l'amène dans la liste. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CarteSuggestion(
    vm: SeanceViewModel,
    surOuvrir: (String) -> Unit,
    surAction: (Question) -> Unit
) {
    val suggeree = vm.questionSuggeree() ?: return
    val etat = vm.etats[suggeree.id] ?: Etat()
    Card(
        onClick = { surOuvrir(suggeree.id) },
        colors = CardDefaults.cardColors(
            containerColor = if (etat.statut == EtatQuestion.EVOQUEE)
                Charte.ambreFond else MaterialTheme.colorScheme.primaryContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                if (etat.statut == EtatQuestion.EVOQUEE) "À CREUSER — ${suggeree.id}" else "QUESTION À POSER — ${suggeree.id}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (etat.statut == EtatQuestion.EVOQUEE) Charte.ambre else Charte.bleu
            )
            Spacer(Modifier.height(6.dp))
            Text(
                suggeree.question,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (suggeree.attendu.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Réponse attendue : ${suggeree.attendu}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            etat.citation?.let { c ->
                Spacer(Modifier.height(6.dp))
                Text(
                    "Entendu : « ${c.extrait} »",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (etat.statut == EtatQuestion.EVOQUEE && suggeree.relance.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Relance : « ${suggeree.relance} »",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = Charte.ambre
                )
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(onClick = { vm.marquer(suggeree.id, EtatQuestion.REPONDUE) }) {
                    Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Répondue")
                }
                OutlinedButton(onClick = { vm.marquer(suggeree.id, EtatQuestion.SANS_OBJET) }) {
                    Text("Sans objet")
                }
                OutlinedButton(onClick = { surAction(suggeree) }) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Action")
                }
                TextButton(onClick = { vm.passerSuggestion() }) {
                    Text("Suivante")
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Filled.SkipNext, null, Modifier.size(18.dp))
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
}

/** Chips de filtre par état, avec compteurs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarreFiltres(vm: SeanceViewModel, filtre: EtatQuestion?, surFiltre: (EtatQuestion?) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FilterChip(
            selected = filtre == null,
            onClick = { surFiltre(null) },
            label = { Text("Toutes (${vm.total()})") }
        )
        EtatQuestion.entries.forEach { statut ->
            val n = vm.etats.count { it.value.statut == statut }
            FilterChip(
                selected = filtre == statut,
                onClick = { surFiltre(if (filtre == statut) null else statut) },
                label = { Text("${statut.libelle} ($n)") }
            )
        }
    }
}

@Composable
private fun ListeQuestions(
    modifier: Modifier,
    etatListe: LazyListState,
    elements: List<Element>,
    etats: Map<String, Etat>,
    surReplier: (String) -> Unit,
    surMarquer: (String, EtatQuestion) -> Unit,
    surNoter: (String) -> Unit,
    surAction: (Question) -> Unit
) {
    LazyColumn(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        state = etatListe
    ) {
        items(
            elements,
            key = { e ->
                when (e) {
                    is Element.Entete -> "s:${e.section.titre}"
                    is Element.Ligne -> e.question.id
                }
            }
        ) { e ->
            when (e) {
                is Element.Entete -> EnteteSection(e) { surReplier(e.section.titre) }
                is Element.Ligne -> LigneGlissable(
                    question = e.question,
                    etat = etats[e.question.id] ?: Etat(),
                    surMarquer = { statut -> surMarquer(e.question.id, statut) },
                    surNoter = { surNoter(e.question.id) },
                    surAction = { surAction(e.question) }
                )
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

/** En-tête de section repliable, avec avancement. */
@Composable
private fun EnteteSection(entete: Element.Entete, surReplier: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = surReplier)
            .padding(top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (entete.repliee) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
            contentDescription = if (entete.repliee) "Déplier" else "Replier",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            entete.section.titre,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        Text(
            "${entete.faites}/${entete.section.questions.size}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Carte de question avec gestes : glisser à droite = répondue, à gauche = sans objet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LigneGlissable(
    question: Question,
    etat: Etat,
    surMarquer: (EtatQuestion) -> Unit,
    surNoter: () -> Unit,
    surAction: () -> Unit
) {
    val etatGlisse = rememberSwipeToDismissBoxState(
        confirmValueChange = { valeur ->
            when (valeur) {
                SwipeToDismissBoxValue.StartToEnd -> surMarquer(EtatQuestion.REPONDUE)
                SwipeToDismissBoxValue.EndToStart -> surMarquer(EtatQuestion.SANS_OBJET)
                SwipeToDismissBoxValue.Settled -> {}
            }
            false
        }
    )
    Box(Modifier.padding(vertical = 4.dp)) {
        SwipeToDismissBox(
            state = etatGlisse,
            backgroundContent = {
                val (fond, libelle, alignement) = when (etatGlisse.dismissDirection) {
                    SwipeToDismissBoxValue.StartToEnd ->
                        Triple(Charte.vertFond, "Répondue", Alignment.CenterStart)
                    SwipeToDismissBoxValue.EndToStart ->
                        Triple(MaterialTheme.colorScheme.surfaceVariant, "Sans objet", Alignment.CenterEnd)
                    SwipeToDismissBoxValue.Settled ->
                        Triple(Color.Transparent, "", Alignment.Center)
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(fond)
                        .padding(horizontal = 20.dp),
                    contentAlignment = alignement
                ) { Text(libelle, fontWeight = FontWeight.SemiBold) }
            }
        ) {
            CarteQuestion(
                question = question,
                etat = etat,
                surMarquer = surMarquer,
                surNoter = surNoter,
                surAction = surAction
            )
        }
    }
}

/** Volet transcription : segments finaux, segment en cours de dictée, saisie manuelle. */
@Composable
private fun VoletTranscription(
    modifier: Modifier,
    vm: SeanceViewModel,
    transcriptionDisponible: Boolean,
    onSegmentManuel: (String) -> Unit
) {
    var saisieManuelle by remember { mutableStateOf("") }
    LazyColumn(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        if (!transcriptionDisponible) {
            item {
                Text(
                    "Transcription vocale indisponible sur cet appareil : " +
                        "saisis les échanges à la main, la détection des questions fonctionne pareil.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
        }
        items(vm.segments) { segment ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        "${segment.intervenant} · ${segment.horodatage}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(segment.texte, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        vm.segmentEnCours?.let { enCours ->
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "En cours de dictée…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(enCours, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(top = 10.dp, bottom = 20.dp)) {
                OutlinedTextField(
                    value = saisieManuelle,
                    onValueChange = { saisieManuelle = it },
                    label = { Text("Ajouter un échange à la main") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        onSegmentManuel(saisieManuelle)
                        saisieManuelle = ""
                    },
                    enabled = saisieManuelle.isNotBlank()
                ) { Text("Ajouter") }
            }
        }
    }
}

@Composable
private fun CarteQuestion(
    question: Question,
    etat: Etat,
    surMarquer: (EtatQuestion) -> Unit,
    surNoter: () -> Unit,
    surAction: () -> Unit
) {
    val fond = when (etat.statut) {
        EtatQuestion.REPONDUE -> Charte.vertFond
        EtatQuestion.EVOQUEE -> Charte.ambreFond
        EtatQuestion.SANS_OBJET -> MaterialTheme.colorScheme.surfaceVariant
        EtatQuestion.A_POSER -> MaterialTheme.colorScheme.surface
    }
    val couleurEtat = when (etat.statut) {
        EtatQuestion.REPONDUE -> Charte.vert
        EtatQuestion.EVOQUEE -> Charte.ambre
        EtatQuestion.SANS_OBJET -> MaterialTheme.colorScheme.onSurfaceVariant
        EtatQuestion.A_POSER -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = fond),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    question.id,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    question.question,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Surface(color = fond, shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, couleurEtat)) {
                    Text(
                        etat.statut.libelle,
                        style = MaterialTheme.typography.labelSmall,
                        color = couleurEtat,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            etat.citation?.let { c ->
                Spacer(Modifier.height(6.dp))
                Text(
                    "« ${c.extrait} »",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "${c.horodatage} · confiance ${c.confiance} % · ${c.origine}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (etat.note.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "note : ${etat.note}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (etat.statut == EtatQuestion.A_POSER) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "attendu : ${question.attendu}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (etat.statut != EtatQuestion.REPONDUE) {
                    TextButton(onClick = { surMarquer(EtatQuestion.REPONDUE) }) { Text("Répondue") }
                }
                if (etat.statut != EtatQuestion.A_POSER) {
                    TextButton(onClick = { surMarquer(EtatQuestion.A_POSER) }) { Text("Rouvrir") }
                }
                TextButton(onClick = { surMarquer(EtatQuestion.SANS_OBJET) }) { Text("Sans objet") }
                TextButton(onClick = surNoter) { Text("Note") }
                TextButton(onClick = surAction) { Text("Action") }
            }
            if (question.pieces.isNotEmpty()) {
                Text(
                    "pièces : ${question.pieces.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
