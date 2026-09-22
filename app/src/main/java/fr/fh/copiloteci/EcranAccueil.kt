package fr.fh.copiloteci

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EcranAccueil(
    vm: SeanceViewModel,
    onDemarrer: () -> Unit,
    onRestaurer: (Journal.Seance, Trame, Boolean) -> Unit
) {
    val context = LocalContext.current
    var trames by remember { mutableStateOf(Trames.lister(context)) }
    var dossier by remember { mutableStateOf("") }
    var participants by remember { mutableStateOf("") }
    var choisie by remember { mutableStateOf<Trame?>(null) }
    var enCours by remember { mutableStateOf(Journal.enCours(context)?.let { Journal.lire(it) }) }
    var historique by remember { mutableStateOf(Journal.historique(context).mapNotNull { Journal.lire(it) }) }
    var messageImport by remember { mutableStateOf("") }
    var reglagesOuverts by remember { mutableStateOf(false) }
    var suppressionSeance by remember { mutableStateOf<Journal.Seance?>(null) }
    var suppressionTrame by remember { mutableStateOf<Trame?>(null) }
    val selection = choisie ?: trames.firstOrNull()

    val importateur = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            messageImport = Trames.importer(context, uri).fold(
                onSuccess = { "Trame « ${it.nom} » importée." },
                onFailure = { "Import impossible : ${it.message}" }
            )
            trames = Trames.lister(context)
            choisie = trames.firstOrNull { it.id == choisie?.id }
        }
    }

    fun ajouterParticipant(nom: String) {
        val actuels = participants.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (actuels.none { it.equals(nom, ignoreCase = true) }) {
            participants = (actuels + nom).joinToString(", ")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Contrôle interne", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = { reglagesOuverts = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Réglages")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    ) { marge ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(marge)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            enCours?.let { seance ->
                val trameSeance = trames.firstOrNull { it.id == seance.trameId }
                Card(
                    colors = CardDefaults.cardColors(containerColor = Charte.ambreFond),
                    border = BorderStroke(1.dp, Charte.ambre),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 18.dp)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            "Séance interrompue",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Charte.ambre
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${seance.dossier.ifBlank { "dossier non renseigné" }} · " +
                                "${trameSeance?.nom ?: seance.trameId} · ${Rapport.formatDuree(seance.secondes)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (trameSeance == null) {
                            Text(
                                "Trame introuvable sur cet appareil : reprise impossible.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { trameSeance?.let { onRestaurer(seance, it, false) } },
                                enabled = trameSeance != null
                            ) { Text(if (seance.cloturee) "Rouvrir la revue" else "Reprendre la séance") }
                            TextButton(onClick = {
                                Journal.archiver(context)
                                enCours = null
                                historique = Journal.historique(context).mapNotNull { Journal.lire(it) }
                            }) { Text("Ranger sans reprendre") }
                        }
                    }
                }
            }

            Text(
                "Préparation de la séance",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Tout reste sur cet appareil : audio, transcription et compte rendu.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = dossier,
                onValueChange = { dossier = it },
                label = { Text("Dossier client") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            val recents = remember { Reglages.dossiersRecents(context) }
            if (recents.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    recents.forEach { nom ->
                        SuggestionChip(onClick = { dossier = nom }, label = { Text(nom) })
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = participants,
                onValueChange = { participants = it },
                label = { Text("Participants (interlocuteurs du client)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            val attendus = selection?.participantsAttendus ?: emptyList()
            if (attendus.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    attendus.forEach { nom ->
                        SuggestionChip(onClick = { ajouterParticipant(nom) }, label = { Text(nom) })
                    }
                }
            }
            Spacer(Modifier.height(22.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Questionnaire",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { importateur.launch(arrayOf("*/*")) }) {
                    Text("Importer une trame (JSON)")
                }
            }
            if (messageImport.isNotBlank()) {
                Text(
                    messageImport,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (messageImport.startsWith("Import impossible"))
                        MaterialTheme.colorScheme.error else Charte.vert
                )
            }
            Spacer(Modifier.height(8.dp))

            trames.forEach { trame ->
                val active = trame.id == selection?.id
                val importee = Trames.estImportee(context, trame.id)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clickable { choisie = trame },
                    colors = CardDefaults.cardColors(
                        containerColor = if (active) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(
                        if (active) 2.dp else 1.dp,
                        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(trame.nom, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (importee) {
                                TextButton(onClick = { suppressionTrame = trame }) { Text("Supprimer") }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${trame.nbQuestions} questions · ${trame.sections.size} sections · environ ${trame.dureeCibleMin} min" +
                                if (importee) " · trame importée" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (trame.source.isNotBlank()) {
                            Text(
                                trame.source,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    val trame = selection ?: return@Button
                    Reglages.memoriserDossier(context, dossier)
                    vm.demarrer(trame, dossier, participants)
                    onDemarrer()
                },
                enabled = selection != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Démarrer la séance")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Pendant l'entretien : la transcription coche les questions abordées, " +
                    "et l'écran garde sous les yeux celles qui restent à poser.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (historique.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                Text(
                    "Historique des séances",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                historique.take(5).forEach { seance ->
                    val trameSeance = trames.firstOrNull { it.id == seance.trameId }
                    val date = if (seance.quandMs > 0)
                        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(seance.quandMs))
                    else "date inconnue"
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                seance.dossier.ifBlank { "Dossier non renseigné" },
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                "$date · ${trameSeance?.nom ?: seance.trameId} · " +
                                    "${seance.etats.count { it.value.statut == EtatQuestion.REPONDUE || it.value.statut == EtatQuestion.SANS_OBJET }} questions traitées",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(
                                    onClick = { trameSeance?.let { onRestaurer(seance, it, true) } },
                                    enabled = trameSeance != null
                                ) { Text("Rouvrir") }
                                TextButton(onClick = { suppressionSeance = seance }) { Text("Supprimer") }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }

    if (reglagesOuverts) {
        DialogueReglages(onFermer = { reglagesOuverts = false })
    }

    suppressionSeance?.let { seance ->
        AlertDialog(
            onDismissRequest = { suppressionSeance = null },
            title = { Text("Supprimer cette séance ?") },
            text = {
                Text(
                    "Le journal de la séance « ${seance.dossier.ifBlank { "sans dossier" }} » et " +
                        "l'audio conservé éventuel seront définitivement supprimés de l'appareil."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    Journal.supprimer(seance.fichier)
                    historique = Journal.historique(context).mapNotNull { Journal.lire(it) }
                    suppressionSeance = null
                }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { suppressionSeance = null }) { Text("Annuler") } }
        )
    }

    suppressionTrame?.let { trame ->
        AlertDialog(
            onDismissRequest = { suppressionTrame = null },
            title = { Text("Supprimer la trame importée ?") },
            text = { Text("« ${trame.nom} » sera retirée de l'appareil. Si une trame embarquée porte le même identifiant, elle réapparaîtra.") },
            confirmButton = {
                TextButton(onClick = {
                    Trames.supprimerImport(context, trame.id)
                    trames = Trames.lister(context)
                    if (choisie?.id == trame.id) choisie = null
                    suppressionTrame = null
                }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { suppressionTrame = null }) { Text("Annuler") } }
        )
    }
}

/** Réglages du cabinet : sensibilité de la détection, préférence hors ligne du moteur vocal. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialogueReglages(onFermer: () -> Unit) {
    val context = LocalContext.current
    var seuil by remember { mutableIntStateOf(Reglages.seuilEvoquee(context)) }
    var horsLigne by remember { mutableStateOf(Reglages.sttHorsLigne(context)) }
    AlertDialog(
        onDismissRequest = onFermer,
        title = { Text("Réglages") },
        text = {
            Column {
                Text(
                    "Sensibilité de la détection",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Nombre de mots-clés distincts entendus pour passer une question en « évoquée ».",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1 to "1 — sensible", 2 to "2 — normal", 3 to "3 — strict").forEach { (valeur, libelle) ->
                        FilterChip(
                            selected = seuil == valeur,
                            onClick = {
                                seuil = valeur
                                Reglages.definirSeuilEvoquee(context, valeur)
                            },
                            label = { Text(libelle) }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Reconnaissance vocale hors ligne",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Demande au moteur du système de travailler sans réseau quand c'est possible " +
                                "(confidentialité renforcée, qualité parfois moindre).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = horsLigne,
                        onCheckedChange = {
                            horsLigne = it
                            Reglages.definirSttHorsLigne(context, it)
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Appliqué au prochain démarrage de la transcription.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = onFermer) { Text("Fermer") } }
    )
}
