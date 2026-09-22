package fr.fh.copiloteci

import android.content.Context

/** Réglages du cabinet, stockés sur l'appareil (SharedPreferences). */
object Reglages {

    private const val FICHIER = "reglages"
    private const val CLE_SEUIL = "seuil_evoquee"
    private const val CLE_STT_HORS_LIGNE = "stt_hors_ligne"
    private const val CLE_DOSSIERS = "dossiers_recents"
    private const val MAX_DOSSIERS = 5

    private fun prefs(context: Context) =
        context.getSharedPreferences(FICHIER, Context.MODE_PRIVATE)

    /** Nombre de mots-clés distincts pour passer une question en « évoquée ». */
    fun seuilEvoquee(context: Context): Int =
        prefs(context).getInt(CLE_SEUIL, Apparieur.SEUIL_EVOQUEE).coerceIn(1, 3)

    fun definirSeuilEvoquee(context: Context, seuil: Int) {
        prefs(context).edit().putInt(CLE_SEUIL, seuil.coerceIn(1, 3)).apply()
    }

    /** Demander au moteur système la reconnaissance hors ligne quand elle existe. */
    fun sttHorsLigne(context: Context): Boolean =
        prefs(context).getBoolean(CLE_STT_HORS_LIGNE, false)

    fun definirSttHorsLigne(context: Context, actif: Boolean) {
        prefs(context).edit().putBoolean(CLE_STT_HORS_LIGNE, actif).apply()
    }

    /** Derniers dossiers clients saisis, le plus récent d'abord. */
    fun dossiersRecents(context: Context): List<String> =
        prefs(context).getString(CLE_DOSSIERS, "").orEmpty()
            .split('\n').filter { it.isNotBlank() }

    fun memoriserDossier(context: Context, dossier: String) {
        val propre = dossier.trim()
        if (propre.isEmpty()) return
        val liste = (listOf(propre) + dossiersRecents(context)
            .filterNot { it.equals(propre, ignoreCase = true) })
            .take(MAX_DOSSIERS)
        prefs(context).edit().putString(CLE_DOSSIERS, liste.joinToString("\n")).apply()
    }
}
