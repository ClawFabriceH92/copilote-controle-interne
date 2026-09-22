package fr.fh.copiloteci

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Service de premier plan pendant la séance : il garantit que la capture micro
 * et la transcription continuent si l'écran s'éteint ou si l'application passe
 * en arrière-plan (sans lui, Android coupe le micro au bout de quelques secondes).
 */
class ServiceSeance : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val canal = NotificationChannel(CANAL, "Séance en cours", NotificationManager.IMPORTANCE_LOW)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(canal)
        val notification = NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Séance de contrôle interne en cours")
            .setContentText("Capture audio et transcription actives — tout reste sur l'appareil.")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(ID, notification)
        }
        return START_STICKY
    }

    companion object {
        private const val ID = 1
        private const val CANAL = "seance"

        fun demarrer(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ServiceSeance::class.java))
        }

        fun arreter(context: Context) {
            context.stopService(Intent(context, ServiceSeance::class.java))
        }
    }
}
