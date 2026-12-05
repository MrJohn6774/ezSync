package io.github.mrjohn6774.ezsync.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.mrjohn6774.ezsync.R
import io.github.mrjohn6774.ezsync.container
import io.github.mrjohn6774.ezsync.core.network.ConnectionState
import io.github.mrjohn6774.ezsync.core.sync.EnginePhase
import io.github.mrjohn6774.ezsync.ui.common.Format
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/**
 * User-started foreground service hosting a sync session (spec 10). Type `connectedDevice`:
 * it maintains a network connection to an external device (the camera's Wi-Fi card).
 * Holds a partial wake lock and a Wi-Fi lock only while running. Not restarted by the system
 * after process death; the user starts the next session.
 */
class SyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var tone: ToneGenerator? = null
    private var observing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = container
        if (intent?.action == ACTION_STOP) {
            c.engine.stop()
            stopSelfCleanly()
            return START_NOT_STICKY
        }
        startForeground(Notifications.ID_SYNC, buildNotification("Starting…", null, null), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        acquireLocks()

        val auto = intent?.getBooleanExtra(EXTRA_AUTO, false) ?: false
        scope.launch {
            val profile = c.activeProfile.first() ?: run { stopSelfCleanly(); return@launch }
            c.engine.start(profile, auto)
            if (!observing) {
                observing = true
                observe()
            }
        }
        return START_NOT_STICKY
    }

    @OptIn(FlowPreview::class)
    private fun observe() {
        val c = container
        scope.launch {
            combine(c.engine.status, c.processor.progress, c.connection.state, c.db.tasks().observePendingCount(), c.activeProfile) { s, p, conn, pending, profile ->
                val title = "${profile?.displayName ?: "Camera"} · ${
                    when {
                        conn !is ConnectionState.Connected -> conn.label
                        s.phase == EnginePhase.DOWNLOADING && p != null -> "Downloading"
                        else -> s.phase.label
                    }
                }"
                val text = buildString {
                    append("${s.importedThisSession} imported")
                    if (pending > 0) append(" · $pending pending")
                    if (p != null) append(" · ${p.filename} ${Format.speed(p.bytesPerSecond)}")
                }
                Triple(title, text, p?.fraction)
            }.sample(750).collect { (title, text, fraction) ->
                getSystemService(NotificationManager::class.java)
                    .notify(Notifications.ID_SYNC, buildNotification(title, text, fraction))
            }
        }
        // Session ended (queue drained in manual mode, card switched, or stopped).
        scope.launch {
            c.engine.status.first { it.running }
            c.engine.status.first { !it.running }
            stopSelfCleanly()
        }
        scope.launch {
            c.engine.imports.collect { file ->
                val s = c.settings.current()
                if (s.soundOnImport) playTone()
                if (s.notifyEachImport) Notifications.alert(this@SyncService, "Imported ${file.originalFilename}", file.relativePath ?: "")
            }
        }
        scope.launch {
            c.connection.state.collect { st ->
                when (st) {
                    is ConnectionState.Error -> Notifications.alert(this@SyncService, st.kind.title, st.kind.action)
                    is ConnectionState.PermissionRequired -> Notifications.alert(this@SyncService, "Permission required", st.reason)
                    else -> Unit
                }
            }
        }
    }

    private fun buildNotification(title: String, text: String?, fraction: Float?) =
        NotificationCompat.Builder(this, Notifications.CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(Notifications.openAppIntent(this))
            .addAction(0, "Stop", PendingIntent.getService(
                this, 1, Intent(this, SyncService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ))
            .apply {
                if (fraction != null) setProgress(1000, (fraction * 1000).toInt(), false)
            }
            .build()

    private fun playTone() {
        runCatching {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80).also { tone = it }
            t.startTone(ToneGenerator.TONE_PROP_ACK, 150)
        }
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ezSync:sync")
                .apply { setReferenceCounted(false); acquire(MAX_LOCK_MS) }
        }
        if (wifiLock == null) {
            // HIGH_PERF keeps the Wi-Fi radio from sleeping with the screen off during transfers.
            wifiLock = getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ezSync:sync")
                .apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun releaseLocks() {
        wakeLock?.takeIf { it.isHeld }?.release(); wakeLock = null
        wifiLock?.takeIf { it.isHeld }?.release(); wifiLock = null
    }

    private fun stopSelfCleanly() {
        releaseLocks()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        container.engine.stop()
        releaseLocks()
        tone?.release()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START = "io.github.mrjohn6774.ezsync.START"
        private const val ACTION_STOP = "io.github.mrjohn6774.ezsync.STOP"
        private const val EXTRA_AUTO = "auto"
        private const val MAX_LOCK_MS = 6L * 60 * 60 * 1000

        /** [auto] = watch the card for new photos; false = only download what is queued. */
        fun start(context: Context, auto: Boolean) {
            ContextCompat.startForegroundService(
                context, Intent(context, SyncService::class.java).setAction(ACTION_START).putExtra(EXTRA_AUTO, auto),
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, SyncService::class.java).setAction(ACTION_STOP))
        }
    }
}
