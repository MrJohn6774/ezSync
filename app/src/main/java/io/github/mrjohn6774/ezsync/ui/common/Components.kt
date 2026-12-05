package io.github.mrjohn6774.ezsync.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mrjohn6774.ezsync.core.network.ConnectionState
import io.github.mrjohn6774.ezsync.core.sync.EngineStatus
import io.github.mrjohn6774.ezsync.ui.theme.StatusColors

/** Combined connection + sync status label (the "Synchronizing" state of spec 6.2). */
fun statusLabel(conn: ConnectionState, engine: EngineStatus): String = when {
    conn is ConnectionState.Connected && engine.running && engine.autoSync -> "Synchronizing · ${engine.phase.label}"
    conn is ConnectionState.Connected && engine.running -> "Connected · ${engine.phase.label}"
    conn is ConnectionState.Reconnecting -> "Reconnecting (attempt ${conn.attempt})"
    else -> conn.label
}

fun statusColor(conn: ConnectionState): Color = when (conn) {
    is ConnectionState.Connected -> StatusColors.imported
    is ConnectionState.Error, is ConnectionState.UnsupportedFirmware, is ConnectionState.PermissionRequired -> StatusColors.failed
    ConnectionState.Disconnected -> Color.Gray
    else -> StatusColors.pending
}

@Composable
fun StatusPill(conn: ConnectionState, engine: EngineStatus, modifier: Modifier = Modifier) {
    val label = statusLabel(conn, engine)
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.semantics { contentDescription = "Card status: $label" },
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (conn.isBusy) {
                CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 2.dp)
            } else {
                Box(Modifier.size(10.dp).background(statusColor(conn), CircleShape))
            }
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String? = null, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.size(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (body != null) {
            Spacer(Modifier.size(6.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (action != null) { Spacer(Modifier.size(16.dp)); action() }
    }
}
