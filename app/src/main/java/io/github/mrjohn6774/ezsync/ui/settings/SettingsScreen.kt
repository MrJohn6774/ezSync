package io.github.mrjohn6774.ezsync.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrjohn6774.ezsync.BuildConfig
import io.github.mrjohn6774.ezsync.core.model.InitialPolicy
import io.github.mrjohn6774.ezsync.core.model.SyncMode
import io.github.mrjohn6774.ezsync.core.settings.AppSettings
import io.github.mrjohn6774.ezsync.core.settings.ThemeMode
import io.github.mrjohn6774.ezsync.ui.common.Format

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: SettingsViewModel, onEditProfile: (String?) -> Unit, onDiagnostics: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val activeId = s.activeProfileId ?: profiles.firstOrNull()?.id

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Header("Card profiles")
            profiles.forEach { p ->
                ListItem(
                    headlineContent = { Text(p.displayName) },
                    supportingContent = {
                        Text("${p.ssid} · ${p.host} · ${p.syncMode.label}" + (p.lastConnectedAt?.let { " · last ${Format.dateTime(it)}" } ?: ""))
                    },
                    leadingContent = {
                        IconButton(onClick = { vm.setActive(p.id) }) {
                            Icon(if (p.id == activeId) Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked,
                                if (p.id == activeId) "Active profile" else "Make ${p.displayName} active")
                        }
                    },
                    trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                    modifier = Modifier.clickable(onClickLabel = "Edit ${p.displayName}") { onEditProfile(p.id) },
                )
            }
            ListItem(
                headlineContent = { Text("Add card profile") },
                leadingContent = { Icon(Icons.Default.Add, null) },
                modifier = Modifier.clickable { onEditProfile(null) },
            )
            HorizontalDivider()

            Header("Synchronization")
            Choice("Default sync mode for new profiles", s.defaultSyncMode, SyncMode.entries, { it.label }) { v -> vm.update { it.copy(defaultSyncMode = v) } }
            Choice("Poll interval", s.pollIntervalSec, AppSettings.POLL_INTERVALS, { "$it seconds" }) { v -> vm.update { it.copy(pollIntervalSec = v) } }
            Choice("Default for new cards", s.defaultInitialPolicy, InitialPolicy.entries, { it.label }) { v -> vm.update { it.copy(defaultInitialPolicy = v) } }
            Choice("Settle delay before import", s.settleDelaySec, listOf(0, 2, 5, 10), { "$it seconds" }) { v -> vm.update { it.copy(settleDelaySec = v) } }
            Choice("Retries per file", s.maxRetries, listOf(0, 1, 3, 5), { "$it" }) { v -> vm.update { it.copy(maxRetries = v) } }
            HorizontalDivider()

            Header("Storage")
            ListItem(
                headlineContent = { Text("Download destination") },
                supportingContent = { Text("JPEG: Pictures/ezSync/…   RAW & video: Download/ezSync/…\nFolder layout is set per card profile. Custom folders (Storage Access Framework) are not available yet.") },
            )
            Choice("Thumbnail cache", s.thumbnailCacheMb, AppSettings.CACHE_SIZES_MB, { "$it MB (applies after restart)" }) { v -> vm.update { it.copy(thumbnailCacheMb = v) } }
            HorizontalDivider()

            Header("Live view & notifications")
            Toggle("Keep screen awake in Live", s.keepScreenOn) { v -> vm.update { it.copy(keepScreenOn = v) } }
            Toggle("Live: always show the latest shot", s.autoShowNew) { v -> vm.update { it.copy(autoShowNew = v) } }
            Toggle("Sound after each import", s.soundOnImport) { v -> vm.update { it.copy(soundOnImport = v) } }
            Toggle("Notification for each import", s.notifyEachImport) { v -> vm.update { it.copy(notifyEachImport = v) } }
            HorizontalDivider()

            Header("Appearance")
            Choice("Theme", s.theme, ThemeMode.entries, { it.label }) { v -> vm.update { it.copy(theme = v) } }
            HorizontalDivider()

            Header("About")
            ListItem(
                headlineContent = { Text("Diagnostics") },
                supportingContent = { Text("Connection, protocol and transfer details. Export a sanitised report.") },
                trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                modifier = Modifier.clickable { onDiagnostics() },
            )
            ListItem(headlineContent = { Text("ezSync ${BuildConfig.VERSION_NAME}") }, supportingContent = {
                Text("Free software under GPL-3.0-or-later. No accounts, ads, analytics or internet access. Talks only to your camera's Wi-Fi card, read-only.")
            })
            ListItem(headlineContent = { Text("Third-party licences") }, supportingContent = {
                Text("AndroidX, Jetpack Compose, Kotlin, kotlinx.coroutines (Apache-2.0); OkHttp, Okio (Apache-2.0); Coil (Apache-2.0); jsoup (MIT).")
            })
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp))
}

@Composable
private fun Toggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    )
}

@Composable
fun <T> Choice(title: String, value: T, options: List<T>, label: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(label(value)) },
            modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Change $title") { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(label(o)) }, onClick = { onSelect(o); open = false })
            }
        }
    }
}
