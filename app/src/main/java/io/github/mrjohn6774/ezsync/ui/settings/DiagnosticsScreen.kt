package io.github.mrjohn6774.ezsync.ui.settings

import io.github.mrjohn6774.ezsync.ui.common.TooltipIconButton
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrjohn6774.ezsync.BuildConfig
import io.github.mrjohn6774.ezsync.core.diagnostics.DiagnosticsLog
import io.github.mrjohn6774.ezsync.core.network.ConnectionState
import io.github.mrjohn6774.ezsync.ui.common.Format
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(vm: SettingsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val conn by vm.connection.collectAsStateWithLifecycle()
    val events by vm.events.collectAsStateWithLifecycle()
    val http by vm.httpCounts.collectAsStateWithLifecycle()
    val sample by vm.firmwareSample.collectAsStateWithLifecycle()
    val card = (conn as? ConnectionState.Connected)?.card

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Diagnostics") },
            navigationIcon = { TooltipIconButton("Back", onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = {
                TooltipIconButton("Export sanitised report", onClick = { scope.launch { context.startActivity(Intent.createChooser(vm.exportIntent(), "Export diagnostics")) } }) {
                    Icon(Icons.Default.Share, "Export sanitised report")
                }
            },
        )
    }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                KV("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
                KV("App", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                KV("Connection", conn.label + ((conn as? ConnectionState.Error)?.detail?.let { " — $it" } ?: ""))
                if (conn is ConnectionState.UnsupportedFirmware) {
                    (conn as ConnectionState.UnsupportedFirmware).details.forEach { KV("Probe", it) }
                }
                card?.let {
                    KV("Card address", "${it.profile.host}:${it.profile.port}")
                    KV("Network", it.viaNetwork)
                    KV("Adapter", it.client.protocol.name)
                    KV("Firmware", it.probe.firmwareVersion ?: "unknown")
                    val caps = it.capabilities
                    KV("Capabilities", listOfNotNull(
                        "folders".takeIf { caps.directoryBrowsing }, "thumbnails".takeIf { caps.thumbnails },
                        "RAW".takeIf { caps.rawDiscovery }, "video".takeIf { caps.videoDownload },
                        "exact sizes".takeIf { caps.exactFileSize }, "timestamps".takeIf { caps.remoteTimestamps },
                        "range".takeIf { caps.httpRange }, "pagination".takeIf { caps.pagination },
                    ).joinToString(", "))
                }
                KV("HTTP errors", if (http.isEmpty()) "none" else http.entries.joinToString { "${it.key}×${it.value}" })
                Text("Exported reports contain no passwords, photos or personal metadata.", style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 8.dp))
                OutlinedButton(onClick = vm::captureFirmwareSample, enabled = card != null) { Text("Include firmware sample (opt-in)") }
                if (sample != null) Text("Firmware sample captured (${sample!!.length} chars, file names anonymised). It will be added to the export.",
                    style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("Recent events", style = MaterialTheme.typography.titleSmall)
            }
            items(events.reversed()) { e ->
                val color = when (e.level) {
                    DiagnosticsLog.Level.ERROR -> MaterialTheme.colorScheme.error
                    DiagnosticsLog.Level.WARN -> Color(0xFFB26A00)
                    DiagnosticsLog.Level.INFO -> MaterialTheme.colorScheme.onSurface
                }
                Text("${Format.time(e.at)} [${e.tag}] ${e.message}", color = color, fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun KV(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(k, Modifier.width(110.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Text(v, style = MaterialTheme.typography.bodyMedium)
    }
}
