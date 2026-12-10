package fr.fh.copiloteci

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Enregistrement audio de la séance (AAC dans un fichier .m4a du stockage privé). */
class Enregistreur(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var fichier: File? = null
    private var suspendu = false

    val enCours: Boolean get() = recorder != null
    val enPause: Boolean get() = suspendu

    fun demarrer(nomBase: String): File? {
        if (recorder != null) return fichier
        val repertoire = File(context.filesDir, "seances").apply { mkdirs() }
        val cible = File(repertoire, "$nomBase.m4a")
        return runCatching {
            val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context)
            else @Suppress("DEPRECATION") MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(16_000)
            r.setAudioEncodingBitRate(64_000)
            r.setOutputFile(cible.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            fichier = cible
            suspendu = false
            cible
        }.getOrElse { e ->
            android.util.Log.w("CopiloteCI", "enregistrement impossible : ${e.message}")
            recorder = null
            fichier = null
            null
        }
    }

    /** Suspend réellement la capture : le fichier cesse de grossir et le micro est relâché. */
    fun suspendre(): Boolean {
        val r = recorder ?: return false
        if (suspendu) return true
        return runCatching {
            r.pause()
            suspendu = true
            true
        }.getOrElse { e ->
            android.util.Log.w("CopiloteCI", "suspension impossible : ${e.message}")
            false
        }
    }

    /** Reprend la capture dans le même fichier, sans décaler les horodatages. */
    fun reprendre(): Boolean {
        val r = recorder ?: return false
        if (!suspendu) return true
        return runCatching {
            r.resume()
            suspendu = false
            true
        }.getOrElse { e ->
            android.util.Log.w("CopiloteCI", "reprise impossible : ${e.message}")
            false
        }
    }

    fun arreter(): File? {
        val r = recorder ?: return fichier
        runCatching { r.stop() }
        runCatching { r.release() }
        recorder = null
        suspendu = false
        return fichier
    }

    fun supprimer(): Boolean {
        // Ne jamais libérer un MediaRecorder actif sans l'arrêter : le descripteur
        // continuerait d'écrire dans un fichier supprimé.
        arreter()
        val f = fichier ?: return false
        fichier = null
        return f.delete()
    }

    /**
     * Détache le fichier courant sans le supprimer : indispensable entre deux séances
     * pour qu'un ancien enregistrement conservé ne soit ni ré-indexé ni effacé par erreur.
     */
    fun oublier() {
        arreter()
        fichier = null
        suspendu = false
    }

    fun chemin(): File? = fichier
}
