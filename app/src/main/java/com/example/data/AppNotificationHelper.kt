package com.example.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R

/**
 * Manages dedicated Android NotificationChannels:
 *  - Container Health Alerts (default priority)
 *  - AI Generation Complete (high priority, invoked by WebView JS Bridge or model downloads)
 */
class AppNotificationHelper(private val context: Context) {

    companion object {
        const val CHANNEL_HEALTH = "termuxdock_health_alerts"
        const val CHANNEL_GENERATION = "termuxdock_generation_complete"
        private const val NOTIF_ID_HEALTH = 4001
        private const val NOTIF_ID_GENERATION = 4002
    }

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val healthChannel = NotificationChannel(
                CHANNEL_HEALTH,
                "Container Health Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Alerts when the local ARM64 AI Gateway container changes health status."
            }

            val generationChannel = NotificationChannel(
                CHANNEL_GENERATION,
                "AI Generation Complete",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications when AI image/text generation or model downloads finish."
            }

            nm.createNotificationChannel(healthChannel)
            nm.createNotificationChannel(generationChannel)
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun notifyHealthEvent(title: String, body: String): Boolean {
        return dispatchNotification(CHANNEL_HEALTH, NOTIF_ID_HEALTH, title, body, NotificationCompat.PRIORITY_DEFAULT)
    }

    fun notifyGenerationComplete(title: String, body: String): Boolean {
        val safeTitle = title.trim().take(80).ifEmpty { "AI Generation Complete" }
        val safeBody = body.trim().take(300).ifEmpty { "Your AI gateway task has completed." }
        return dispatchNotification(CHANNEL_GENERATION, NOTIF_ID_GENERATION, safeTitle, safeBody, NotificationCompat.PRIORITY_HIGH)
    }

    fun openAppNotificationSettings(): Boolean {
        val intent = Intent().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                action = Settings.ACTION_APP_NOTIFICATION_SETTINGS
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            } else {
                action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                data = Uri.fromParts("package", context.packageName, null)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun dispatchNotification(
        channelId: String,
        notifId: Int,
        title: String,
        body: String,
        priority: Int
    ): Boolean {
        if (!hasNotificationPermission()) return false
        ensureChannel()
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(priority)
            .setAutoCancel(true)
            .build()

        return runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
            true
        }.getOrDefault(false)
    }
}
