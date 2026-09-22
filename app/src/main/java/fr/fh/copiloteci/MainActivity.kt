package fr.fh.copiloteci

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import java.io.File

private enum class Ecran { ACCUEIL, SEANCE, REVUE }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ThemeCopilote { Application() } }
    }
}

@Composable
private fun Application() {
    val context = LocalContext.current
    val vm: SeanceViewModel = viewModel()
    var ecran by remember { mutableStateOf(Ecran.ACCUEIL) }
    var confirmerFin by remember { mutableStateOf(false) }
    var questionAudio by remember { mutableStateOf(false) }
    var erreurTranscription by remember { mutableStateOf("") }

    val enregistreur = remember { Enregistreur(context) }
    var transcription by remember { mutableStateOf<Transcription?>(null) }
    var transcriptionAvantPause by remember { mutableStateOf(false) }

    fun creerTranscription(): Transcription = Transcription(
        context = context,
        prefererHorsLigne = Reglages.sttHorsLigne(context),
        onSegment = { texte, final -> vm.ajouterSegment("Intervenant", texte, final) },
        onErreur = { erreurTranscription = it }
    )

    fun demarrerCapture() {
        ServiceSeance.demarrer(context)
        val fichier = enregistreur.demarrer("seance-${System.currentTimeMillis()}")
        if (fichier != null) vm.journaliserAudio(fichier.absolutePath)
        val t = creerTranscription()
        transcription = t
        if (t.disponible) {
            t.demarrer()
            vm.activerTranscription(true)
        }
    }

    fun arreterCapture() {
        transcription?.arreter()
        vm.activerTranscription(false)
        enregistreur.arreter()
        ServiceSeance.arreter(context)
    }

    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { accords ->
        if (accords[Manifest.permission.RECORD_AUDIO] == true && vm.trame != null) demarrerCapture()
    }

    fun demarrerCaptureAvecPermission() {
        val accorde = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (accorde) {
            demarrerCapture()
        } else {
            val demandes = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                demandes += Manifest.permission.POST_NOTIFICATIONS
            }
            permissions.launch(demandes.toTypedArray())
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            vm.tic()
        }
    }

    // Écran maintenu allumé pendant la séance : la checklist doit rester sous les yeux.
    val fenetre = (context as? Activity)?.window
    DisposableEffect(ecran) {
        if (ecran == Ecran.SEANCE) fenetre?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { fenetre?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    DisposableEffect(Unit) {
        onDispose {
            transcription?.arreter()
            enregistreur.arreter()
            ServiceSeance.arreter(context)
        }
    }

    when (ecran) {
        Ecran.ACCUEIL -> EcranAccueil(
            vm = vm,
            onDemarrer = {
                demarrerCaptureAvecPermission()
                ecran = Ecran.SEANCE
            },
            onRestaurer = { seance, trameReprise, archive ->
                vm.restaurer(trameReprise, seance, archive)
                if (archive || seance.cloturee) {
                    ecran = Ecran.REVUE
                } else {
                    demarrerCaptureAvecPermission()
                    ecran = Ecran.SEANCE
                }
            }
        )

        Ecran.SEANCE -> EcranSeance(
            vm = vm,
            transcriptionDisponible = transcription?.disponible ?: true,
            erreurTranscription = erreurTranscription,
            onBasculerMicro = {
                val t = transcription
                if (t != null && vm.transcriptionActive) {
                    t.arreter()
                    vm.activerTranscription(false)
                } else if (vm.enregistrement) {
                    val nouveau = t ?: creerTranscription()
                    transcription = nouveau
                    if (nouveau.disponible) {
                        nouveau.demarrer()
                        vm.activerTranscription(true)
                    }
                }
            },
            onBasculerPause = {
                if (vm.enregistrement) {
                    // Vraie pause : audio, transcription et chrono s'arrêtent ensemble,
                    // les horodatages restent alignés sur l'enregistrement.
                    transcriptionAvantPause = vm.transcriptionActive
                    transcription?.arreter()
                    vm.activerTranscription(false)
                    enregistreur.pause()
                    vm.basculerEnregistrement()
                } else {
                    enregistreur.reprendre()
                    if (transcriptionAvantPause) {
                        val t = transcription ?: creerTranscription()
                        transcription = t
                        if (t.disponible) {
                            t.demarrer()
                            vm.activerTranscription(true)
                        }
                    }
                    vm.basculerEnregistrement()
                }
            },
            onSegmentManuel = { vm.ajouterSegment("Saisie manuelle", it, true) },
            onTerminer = { confirmerFin = true }
        )

        Ecran.REVUE -> EcranRevue(
            vm = vm,
            onReprendre = if (vm.modeArchive) null else {
                {
                    vm.rouvrir()
                    demarrerCaptureAvecPermission()
                    ecran = Ecran.SEANCE
                }
            },
            onExporter = {
                val contenu = Rapport.texte(vm)
                val nom = Rapport.nomFichier(vm)
                val pied = "${vm.dossier.ifBlank { "séance" }} — " +
                    java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.FRANCE).format(java.util.Date())
                val md = Rapport.ecrireMarkdown(context, nom, contenu)
                val pdf = Rapport.ecrirePdf(context, nom, contenu, pied)
                val fichiers = listOf(pdf, md) + Rapport.audiosConserves(vm)
                Rapport.partager(context, "Compte rendu de contrôle interne — ${vm.dossier}", fichiers)
            },
            onNouvelleSeance = {
                arreterCapture()
                vm.archiverJournal()
                vm.reinitialiser()
                transcription = null
                erreurTranscription = ""
                ecran = Ecran.ACCUEIL
            }
        )
    }

    if (confirmerFin) {
        AlertDialog(
            onDismissRequest = { confirmerFin = false },
            title = { Text("Terminer la séance ?") },
            text = {
                Text(
                    "La capture audio et la transcription seront arrêtées. " +
                        "La séance restera reprenable depuis l'écran de revue."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmerFin = false
                    arreterCapture()
                    vm.cloturer()
                    val audioPresent = enregistreur.chemin() != null ||
                        vm.audios.any { File(it).exists() }
                    if (audioPresent) questionAudio = true else ecran = Ecran.REVUE
                }) { Text("Terminer") }
            },
            dismissButton = {
                TextButton(onClick = { confirmerFin = false }) { Text("Poursuivre la séance") }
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
                        "Conserver : le fichier reste dans l'application, attaché au dossier.\n" +
                        "Effacer : l'enregistrement est supprimé tout de suite, la transcription est conservée."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    // Le fichier est détaché : plus rien ne peut le supprimer par mégarde.
                    enregistreur.liberer()
                    questionAudio = false
                    ecran = Ecran.REVUE
                }) { Text("Conserver") }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.audios.forEach { runCatching { File(it).delete() } }
                    enregistreur.supprimer()
                    questionAudio = false
                    ecran = Ecran.REVUE
                }) { Text("Effacer") }
            }
        )
    }
}
