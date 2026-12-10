package fr.fh.copiloteci

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Politique de conservation : au-delà de [RETENTION_JOURS], les enregistrements audio
 * et les comptes rendus sont supprimés à l'ouverture de l'application.
 *
 * La spec prévoit une politique par cabinet (30/60/90 jours) ; la valeur est centralisée
 * ici en attendant l'écran de réglages. Une valeur <= 0 désactive la purge.
 */
object Purge {

    const val RETENTION_JOURS = 90

    fun purger(context: Context, jours: Int = RETENTION_JOURS) {
        if (jours <= 0) return
        val limite = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(jours.toLong())

        supprimerAvant(File(context.filesDir, "seances"), limite, setOf("m4a"))
        supprimerAvant(File(context.filesDir, "rapports"), limite, setOf("md", "pdf"))
        IndexSeances.purger(context, limite)
    }

    private fun supprimerAvant(repertoire: File, limiteMs: Long, extensions: Set<String>) {
        val fichiers = repertoire.listFiles() ?: return
        fichiers.forEach { fichier ->
            if (fichier.isFile &&
                fichier.extension.lowercase() in extensions &&
                fichier.lastModified() < limiteMs
            ) {
                fichier.delete()
            }
        }
    }
}
