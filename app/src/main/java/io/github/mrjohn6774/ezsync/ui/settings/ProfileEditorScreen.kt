package io.github.mrjohn6774.ezsync.ui.settings

import io.github.mrjohn6774.ezsync.ui.common.TooltipIconButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.mrjohn6774.ezsync.core.database.CardProfile
import io.github.mrjohn6774.ezsync.core.model.ConnectMethod
import io.github.mrjohn6774.ezsync.core.model.FolderOrganization
import io.github.mrjohn6774.ezsync.core.model.ProtocolType
import io.github.mrjohn6774.ezsync.core.model.SyncMode
import io.github.mrjohn6774.ezsync.ui.common.Format

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditorScreen(vm: SettingsViewModel, profileId: String?, onDone: () -> Unit) {
    var loaded by remember { mutableStateOf<CardProfile?>(null) }
    var hasPassword by remember { mutableStateOf(false) }
    LaunchedEffect(profileId) {
        val (p, has) = vm.loadProfile(profileId)
        loaded = p; hasPassword = has
    }
    val base = loaded ?: return

    var name by remember(base) { mutableStateOf(base.displayName) }
    var ssid by remember(base) { mutableStateOf(base.ssid) }
    var bssid by remember(base) { mutableStateOf(base.bssid.orEmpty()) }
    var host by remember(base) { mutableStateOf(base.host) }
    var port by remember(base) { mutableStateOf(base.port.toString()) }
    var password by remember(base) { mutableStateOf<String?>(null) }
    var showPassword by remember { mutableStateOf(false) }
    var protocol by remember(base) { mutableStateOf(base.protocolType) }
    var method by remember(base) { mutableStateOf(if (base.connectMethod == ConnectMethod.MANUAL) ConnectMethod.AUTO else base.connectMethod) }
    var mode by remember(base) { mutableStateOf(base.syncMode) }
    var folders by remember(base) { mutableStateOf(base.folderOrganization) }
    var confirmDelete by remember { mutableStateOf(false) }

    val portValid = port.toIntOrNull()?.let { it in 1..65535 } == true
    val hostValid = host.isNotBlank() && host.none { it.isWhitespace() || it == '/' }
    val valid = name.isNotBlank() && ssid.isNotBlank() && hostValid && portValid

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (profileId == null) "New card profile" else "Edit card profile") },
            navigationIcon = { TooltipIconButton("Back", onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = {
                if (profileId != null) TooltipIconButton("Delete profile", onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Delete profile") }
            },
        )
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(ssid, { ssid = it }, label = { Text("Wi-Fi name (SSID)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = password ?: "",
                onValueChange = { password = it },
                label = { Text("Wi-Fi password") },
                placeholder = { Text(if (hasPassword) "Saved (encrypted) — type to replace" else "Not set") },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TooltipIconButton(if (showPassword) "Hide password" else "Show password", onClick = { showPassword = !showPassword }) {
                        Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (showPassword) "Hide password" else "Show password")
                    }
                },
                supportingText = { Text("Used only for the \"Request connection\" method. Stored with Android Keystore encryption.") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(bssid, { bssid = it }, label = { Text("BSSID (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(host, { host = it.trim() }, label = { Text("Card address (IP or hostname)") }, singleLine = true,
                isError = !hostValid, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text("Port") }, singleLine = true, isError = !portValid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())

            Choice("Connection method", method, ConnectMethod.selectable, {
                when (it) {
                    ConnectMethod.AUTO, ConnectMethod.MANUAL ->
                        "Connected Wi-Fi — use the card's Wi-Fi when the phone is already on it (main or secondary Wi-Fi). Never changes your Wi-Fi."
                    ConnectMethod.ASSISTED ->
                        "Request connection — Android joins the card after an approval dialog. On many phones this disconnects your current Wi-Fi."
                }
            }) { method = it }
            Choice("Protocol", protocol, listOf(ProtocolType.AUTO, ProtocolType.EZSHARE_DIRECTORY, ProtocolType.EZSHARE_PHOTO), {
                when (it) {
                    ProtocolType.AUTO -> "Detect automatically"
                    ProtocolType.EZSHARE_DIRECTORY -> "ez Share directory listing (/dir)"
                    ProtocolType.EZSHARE_PHOTO -> "ez Share photo gallery (/photo)"
                    ProtocolType.MOCK -> "Mock"
                }
            }) { protocol = it }
            Choice("Sync mode", mode, SyncMode.entries, { it.label }) { mode = it }
            Choice("Folder layout", folders, FolderOrganization.entries, { it.label }) { folders = it }

            if (profileId != null) {
                Text(
                    "First-connection choice: ${base.initialPolicy?.label ?: "not chosen yet"}" +
                        (base.baselineAt?.let { " · snapshot ${Format.dateTime(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = { vm.resetBaseline(base); onDone() }) { Text("Ask again on next connection") }
            }

            Button(
                enabled = valid,
                onClick = {
                    vm.saveProfile(
                        base.copy(
                            displayName = name.trim(), ssid = ssid.trim(), bssid = bssid.trim().ifEmpty { null },
                            host = host.trim(), port = port.toInt(), protocolType = protocol, connectMethod = method,
                            syncMode = mode, folderOrganization = folders,
                        ),
                        password,
                    )
                    onDone()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save") }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${base.displayName}?") },
            text = { Text("Removes the profile, its import history and queue from ezSync. Photos already saved on this phone and files on the card are not deleted.") },
            confirmButton = { TextButton(onClick = { vm.deleteProfile(base); confirmDelete = false; onDone() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
