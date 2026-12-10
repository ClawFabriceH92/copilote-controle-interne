package fr.fh.copiloteci

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Ecran { ACCUEIL, SEANCE, REVUE }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Questions, citations et transcription ne doivent apparaître ni dans les captures
        // d'écran ni dans l'aperçu du sélecteur de tâches.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        // Rétention : purge des enregistrements et rapports au-delà de la durée configurée.
        lifecycleScope.launch(Dispatchers.IO) { Purge.purger(applicationContext) }

        setContent { ThemeCopilote { Application() } }
    }
}

@Composable
private fun Application() {
    val context = LocalContext.current
    val vm: SeanceViewModel = viewModel()
    var ecran by remember { mutableStateOf(Ecran.ACCUEIL) }
    var questionAudio by remember { mutableStateOf(false) }
    var conserverAudio by remember { mutableStateOf<Boolean?>(null) }
    var confirmationSortie by remember { mutableStateOf(false) }
    var erreurExport by remember { mutableStateOf<String?>(null) }

    val enregistreur = remember { Enregistreur(context) }
    var transcription by remember { mutableStateOf<Transcription?>(null) }

    fun nouvelleTranscription() = Transcription(
        context = context,
        onSegment = { texte, final -> vm.ajouterSegment("Intervenant", texte, final) },
        onErreur = { message ->
            vm.signalerErreurTranscription(message)
            vm.activerTranscription(false)
        }
    )

    /** Démarre l'audio puis, seulement s'il a réellement démarré, la transcription. */
    fun lancerCapture() {
        val fichier = enregistreur.demarrer("seance-${System.currentTimeMillis()}")
        vm.activerCapture(fichier != null)
        if (fichier == null) return

        val t = nouvelleTranscription()
        transcription = t
        if (t.disponible) {
            vm.activerTranscription(t.demarrer())
        } else {
            vm.activerTranscription(false)
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { accordee ->
        if (accordee && vm.trame != null) {
            lancerCapture()
        } else if (!accordee) {
            vm.activerCapture(false)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            vm.tic()
        }
    }

    // Un retour arrière pendant la séance ne doit pas jeter l'entretien en cours sans confirmation.
    BackHandler(enabled = ecran == Ecran.SEANCE) { confirmationSortie = true }

    DisposableEffect(Unit) {
        onDispose {
            transcription?.arreter()
            enregistreur.arreter()
        }
    }

    when (ecran) {
        Ecran.ACCUEIL -> EcranAccueil(vm) {
            val accord = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (accord) {
                lancerCapture()
            } else {
                vm.activerCapture(false)
                permission.launch(Manifest.permission.RECORD_AUDIO)
            }
            ecran = Ecran.SEANCE
        }

        Ecran.SEANCE -> EcranSeance(
            vm = vm,
            transcriptionDisponible = transcription?.disponible ?: false,
            onBasculerMicro = {
                val t = transcription
                if (t != null && vm.transcriptionActive) {
                    t.arreter()
                    vm.activerTranscription(false)
                } else {
                    val nouveau = t ?: nouvelleTranscription().also { transcription = it }
                    if (nouveau.disponible) {
                        vm.activerTranscription(nouveau.demarrer())
                    } else {
                        vm.signalerErreurTranscription(
                            "Aucun moteur de reconnaissance vocale hors ligne sur cet appareil : " +
                                "la saisie manuelle reste possible."
                        )
                    }
                }
            },
            onBasculerCapture = {
                if (vm.enregistrement) {
                    if (enregistreur.suspendre()) {
                        transcription?.suspendre()
                        vm.suspendre()
                    } else {
                        vm.signalerErreurAudio("Impossible de suspendre l'enregistrement audio.")
                    }
                } else {
                    if (enregistreur.reprendre()) {
                        transcription?.reprendre()
                        vm.reprendre()
                    } else {
                        vm.signalerErreurAudio("Impossible de reprendre l'enregistrement audio.")
                    }
                }
            },
            onSegmentManuel = { vm.ajouterSegment("Saisie manuelle", it, true) },
            onTerminer = {
                transcription?.arreter()
                vm.activerTranscription(false)
                enregistreur.arreter()
                questionAudio = true
            }
        )

        Ecran.REVUE -> EcranRevue(
            vm = vm,
            cheminAudio = if (conserverAudio == true) enregistreur.chemin()?.absolutePath else null,
            onExporter = {
                erreurExport = runCatching {
                    val contenu = Rapport.texte(vm)
                    val nom = Rapport.nomFichier(vm)
                    val md = Rapport.ecrireMarkdown(context, nom, contenu)
                    val pdf = Rapport.ecrirePdf(context, nom, contenu)
                    if (conserverAudio == true) {
                        IndexSeances.enregistrerRapport(context, vm.dossier, enregistreur.chemin(), pdf)
                    }
                    Rapport.partager(context, "Compte rendu de contrôle interne — ${vm.dossier}", listOf(pdf, md))
                }.exceptionOrNull()?.let { "Export impossible : ${it.message ?: it.javaClass.simpleName}" }
            },
            onNouvelleSeance = {
                // « Conserver » doit réellement conserver : le fichier n'est supprimé que si
                // l'utilisateur a explicitement choisi « Effacer ».
                if (conserverAudio != true) enregistreur.supprimer()
                enregistreur.oublier()
                transcription?.arreter()
                transcription = null
                vm.reinitialiser()
                conserverAudio = null
                ecran = Ecran.ACCUEIL
            }
        )
    }

    if (questionAudio) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("Enregistrement audio de la séance") },
            text = {
                Text(
                    "Que fait-on de l'enregistrement ? Il sert de preuve de ce qui a été dit " +
                        "pendant l'entretien.\n\n" +
                        "Conserver : le fichier reste dans le stockage privé de l'application ; " +
                        "il est référencé dans l'index des séances (dossier, date) et n'est pas " +
                        "supprimé à la séance suivante.\n" +
                        "Effacer : l'enregistrement est supprimé tout de suite, la transcription est conservée."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    conserverAudio = true
                    IndexSeances.enregistrerAudio(context, vm.dossier, enregistreur.chemin())
                    questionAudio = false
                    ecran = Ecran.REVUE
                }) { Text("Conserver") }
            },
            dismissButton = {
                TextButton(onClick = {
                    enregistreur.supprimer()
                    conserverAudio = false
                    questionAudio = false
                    ecran = Ecran.REVUE
                }) { Text("Effacer") }
            }
        )
    }

    if (confirmationSortie) {
        AlertDialog(
            onDismissRequest = { confirmationSortie = false },
            title = { Text("Quitter la séance ?") },
            text = {
                Text(
                    "L'enregistrement et la transcription seront arrêtés. La séance non exportée " +
                        "sera perdue (aucune reprise possible dans cette version)."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmationSortie = false
                    transcription?.arreter()
                    enregistreur.arreter()
                    (context as? Activity)?.finish()
                }) { Text("Quitter") }
            },
            dismissButton = {
                TextButton(onClick = { confirmationSortie = false }) { Text("Rester") }
            }
        )
    }

    erreurExport?.let { message ->
        AlertDialog(
            onDismissRequest = { erreurExport = null },
            title = { Text("Export impossible") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { erreurExport = null }) { Text("Fermer") } }
        )
    }
}
