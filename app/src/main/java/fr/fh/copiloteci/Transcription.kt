package fr.fh.copiloteci

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Transcription en direct via le moteur de reconnaissance **hors ligne** de l'appareil.
 *
 * Choix de confidentialité : l'application n'a pas la permission INTERNET et n'utilise
 * que `createOnDeviceSpeechRecognizer` (API 31+). Si l'appareil ne propose pas de moteur
 * de reconnaissance local, la transcription est désactivée : les segments restent
 * saisissables à la main, aucune parole n'est envoyée à un service distant.
 *
 * Le module whisper.cpp local arrivera en version suivante ; l'application
 * fonctionne sans lui.
 */
class Transcription(
    private val context: Context,
    private val onSegment: (String, Boolean) -> Unit,
    private val onErreur: (String) -> Unit = {}
) : RecognitionListener {

    private var recognizer: SpeechRecognizer? = null
    private var actif = false
    private var suspendu = false
    private var echecsConsecutifs = 0

    /** Vrai uniquement si un moteur de reconnaissance strictement local est disponible. */
    val disponible: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    }

    fun demarrer(): Boolean {
        if (actif) return true
        if (!disponible) {
            onErreur(
                "Aucun moteur de reconnaissance vocale hors ligne sur cet appareil : " +
                    "transcription désactivée (saisie manuelle possible)."
            )
            return false
        }
        actif = true
        suspendu = false
        echecsConsecutifs = 0
        lancer()
        return actif
    }

    fun arreter() {
        actif = false
        suspendu = false
        echecsConsecutifs = 0
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    /** Coupe l'écoute sans détruire le moteur, pour une reprise rapide. */
    fun suspendre() {
        if (!actif || suspendu) return
        suspendu = true
        runCatching { recognizer?.stopListening() }
    }

    fun reprendre() {
        if (!actif || !suspendu) return
        suspendu = false
        echecsConsecutifs = 0
        lancer()
    }

    private fun lancer() {
        if (!actif || suspendu) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            arreterAvecErreur("moteur de reconnaissance hors ligne indisponible")
            return
        }
        runCatching {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context).also {
                    it.setRecognitionListener(this)
                }
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                // Ceinture et bretelles : même si le service par défaut était choisi,
                // il ne doit pas sortir sur le réseau.
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            recognizer?.startListening(intent)
        }.onFailure { e ->
            dernierErreur("démarrage impossible : ${e.message}")
            arreter()
            onErreur("Transcription impossible : ${e.message ?: "moteur hors ligne indisponible"}")
        }
    }

    private fun dernierErreur(message: String) {
        Log.w("CopiloteCI", "transcription : $message")
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}

    override fun onError(error: Int) {
        val message = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH -> "aucune parole reconnue"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "silence"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "moteur occupé"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "micro non autorisé"
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "réseau indisponible"
            SpeechRecognizer.ERROR_CLIENT -> "client invalide"
            else -> "erreur $error"
        }
        if (suspendu || !actif) return

        when (error) {
            // Silences et absences de parole : normaux, on relance sans compter d'échec.
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> relancer()

            // Moteur occupé : quelques tentatives suffisent.
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                echecsConsecutifs += 1
                if (echecsConsecutifs > MAX_ECHECS_TRANSIENT) arreterAvecErreur(message)
                else relancer()
            }

            // Réseau : ne doit jamais arriver en mode hors ligne, mais on abandonne vite.
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                echecsConsecutifs += 1
                if (echecsConsecutifs > MAX_ECHECS_RESEAU) {
                    arreterAvecErreur("$message — la transcription exige un moteur hors ligne")
                } else {
                    relancer()
                }
            }

            // Erreurs non récupérables : inutile de boucler toutes les 400 ms.
            else -> arreterAvecErreur(message)
        }
    }

    private fun arreterAvecErreur(message: String) {
        dernierErreur(message)
        arreter()
        onErreur("Transcription arrêtée : $message")
    }

    private fun relancer() {
        if (!actif || suspendu) return
        runCatching { recognizer?.cancel() }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ lancer() }, 400)
    }

    override fun onPartialResults(partialResults: Bundle?) {
        if (suspendu) return
        echecsConsecutifs = 0
        extraire(partialResults)?.let { onSegment(it, false) }
    }

    override fun onResults(results: Bundle?) {
        echecsConsecutifs = 0
        // Un résultat final arrivé pendant la suspension correspond à l'audio déjà capté :
        // on le conserve, mais on ne relance pas l'écoute tant que la séance est en pause.
        extraire(results)?.let { onSegment(it, true) }
        relancer()
    }

    override fun onEvent(eventType: Int, params: Bundle?) {}

    private fun extraire(bundle: Bundle?): String? {
        val listes = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return null
        return listes.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
    }

    private companion object {
        const val MAX_ECHECS_TRANSIENT = 5
        const val MAX_ECHECS_RESEAU = 3
    }
}
