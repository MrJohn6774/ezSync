package io.github.mrjohn6774.ezsync.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.mrjohn6774.ezsync.MainActivity
import io.github.mrjohn6774.ezsync.R

object Notifications {
    const val CHANNEL_SYNC = "sync"
    const val CHANNEL_EVENTS = "events"
    const val ID_SYNC = 1
    const val ID_EVENT = 2

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SYNC, "Sync session", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while ezSync is connected to a camera card"
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_EVENTS, "Imports and problems", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "New imports (optional) and problems that need attention"
            },
        )
    }

    fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** One-off alert, e.g. "Approve Wi-Fi connection" or "Storage full". */
    fun alert(context: Context, title: String, text: String) {
        val n = NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent(context))
            .setAutoCancel(true)
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(ID_EVENT, n) }
    }
}
