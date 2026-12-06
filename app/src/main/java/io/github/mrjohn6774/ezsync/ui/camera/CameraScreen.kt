package io.github.mrjohn6774.ezsync.ui.camera

import io.github.mrjohn6774.ezsync.ui.common.TooltipIconButton
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.outlined.CheckCircle
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrjohn6774.ezsync.core.protocol.ThumbnailRotations
import coil3.compose.AsyncImage
import androidx.core.net.toUri
import io.github.mrjohn6774.ezsync.ui.common.PhoneOnlyBadge
import io.github.mrjohn6774.ezsync.core.model.FileKind
import io.github.mrjohn6774.ezsync.core.model.InitialPolicy
import io.github.mrjohn6774.ezsync.core.network.ConnectionState
import io.github.mrjohn6774.ezsync.core.network.ErrorKind
import io.github.mrjohn6774.ezsync.ui.common.EmptyState
import io.github.mrjohn6774.ezsync.ui.common.Format
import io.github.mrjohn6774.ezsync.ui.common.StatusPill
import io.github.mrjohn6774.ezsync.ui.theme.StatusColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(vm: CameraViewModel, onOpenSettings: () -> Unit, onOpenInGallery: (String) -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.openInGallery.collect(onOpenInGallery) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) {
        s.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }
    val connected = s.connection is ConnectionState.Connected
    val selecting = s.selection.isNotEmpty()

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(s.profile?.displayName ?: "Camera", style = MaterialTheme.typography.titleLarge)
                            StatusPill(s.connection, s.engine, Modifier.padding(top = 2.dp))
                        }
                    },
                    actions = {
                        if (connected) {
                            TooltipIconButton("Refresh card listing", onClick = { vm.load() }) { Icon(Icons.Default.Refresh, "Refresh card listing") }
                            TooltipIconButton(if (s.grid) "Show as list" else "Show as grid", onClick = vm::toggleGrid) {
                                Icon(if (s.grid) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                                    if (s.grid) "Show as list" else "Show as grid")
                            }
                            SortMenu(s.sort, vm::setSort)
                            OverflowMenu(s, vm)
                        }
                    },
                )
            },
            bottomBar = {
                if (selecting) {
                    BottomAppBar {
                        TooltipIconButton("Clear selection", onClick = vm::clearSelection) { Icon(Icons.Default.Close, "Clear selection") }
                        Text("${s.selection.size} selected", Modifier.weight(1f))
                        TooltipIconButton("Select all visible", onClick = vm::selectAllVisible) { Icon(Icons.Default.SelectAll, "Select all visible") }
                        Button(onClick = vm::importSelected, Modifier.padding(end = 12.dp)) {
                            Icon(Icons.Default.Download, null); Spacer(Modifier.width(6.dp)); Text("Import")
                        }
                    }
                }
            },
            floatingActionButton = {
                if (connected && !selecting) {
                    val syncing = s.engine.running && s.engine.autoSync
                    ExtendedFloatingActionButton(
                        onClick = { if (syncing) vm.stopAutoSync() else vm.startAutoSync() },
                        icon = { Icon(if (syncing) Icons.Default.Stop else Icons.Default.PlayArrow, null) },
                        text = { Text(if (syncing) "Stop auto-sync" else "Start auto-sync") },
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                if (!connected) {
                    DisconnectedPanel(s, onConnect = { vm.connect() }, onDisconnect = vm::disconnect, onOpenSettings = onOpenSettings)
                } else {
                    Column(Modifier.fillMaxSize()) {
                        Breadcrumbs(s.path.orEmpty(), vm::navigateTo, onDisconnect = vm::disconnect)
                        FilterRow(s.filter, s.capabilities?.rawDiscovery != false, vm::setFilter)
                        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
                        PullToRefreshBox(isRefreshing = s.loading, onRefresh = { vm.load() }, modifier = Modifier.fillMaxSize()) {
                            if (s.items.isEmpty() && !s.loading) {
                                EmptyState(Icons.Default.Image, "Nothing here", body = if (s.totalInFolder > 0) "No files match this filter." else "This folder is empty.")
                            } else if (s.grid) {
                                RemoteGrid(s, vm)
                            } else {
                                RemoteList(s, vm)
                            }
                        }
                    }
                }
            }
        }

        // Drawn over the folder (not instead of it) so the grid keeps its scroll position.
        s.previewItem?.takeIf { connected }?.let { item ->
            BackHandler(onBack = vm::closePreview)
            CardPreview(
                item, progress, vm.rotations,
                onClose = vm::closePreview,
                onImport = vm::importPreview,
                onOpenInGallery = { vm.openInGallery(item.entry) },
            )
        }
    }

    if (s.askPolicy) PolicyDialog(onChoose = vm::choosePolicy)
}

@Composable
private fun DisconnectedPanel(s: CameraUiState, onConnect: () -> Unit, onDisconnect: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val conn = s.connection
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.CameraAlt, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(s.profile?.displayName ?: "No card profile", style = MaterialTheme.typography.headlineSmall)
        s.profile?.let {
            Text("Wi-Fi ${it.ssid} · ${it.host}:${it.port} · ${it.connectMethod.label}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(24.dp))
        val hint = when (conn) {
            is ConnectionState.Error -> "${conn.kind.title}. ${conn.kind.action}" + (conn.detail?.let { "\n($it)" } ?: "")
            is ConnectionState.UnsupportedFirmware -> "The card answered, but ezSync doesn't recognise its web interface. Export diagnostics from Settings."
            is ConnectionState.PermissionRequired -> "Permission required: ${conn.reason}"
            is ConnectionState.ConnectionLost -> "Connection lost: ${conn.reason}. Wake the camera or extend its standby timer."
            is ConnectionState.Reconnecting -> "Reconnecting… attempt ${conn.attempt}. Wake the camera if it went to sleep."
            ConnectionState.AwaitingApproval -> "Approve the Wi-Fi connection in the system dialog."
            else -> null
        }
        if (hint != null) {
            Card(Modifier.fillMaxWidth()) {
                Text(hint, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(16.dp))
        }
        if (conn.isBusy) {
            OutlinedButton(onClick = onDisconnect) { Text("Cancel") }
        } else {
            Button(onClick = onConnect, enabled = s.profile != null) {
                Icon(Icons.Default.Wifi, null); Spacer(Modifier.width(8.dp)); Text("Connect")
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }) { Text("Open Wi-Fi settings") }
            if (conn is ConnectionState.Error && conn.kind == ErrorKind.UNSUPPORTED_FIRMWARE || conn is ConnectionState.UnsupportedFirmware) {
                TextButton(onClick = onOpenSettings) { Text("Diagnostics") }
            }
        }
    }
}

@Composable
private fun Breadcrumbs(path: String, onNavigate: (String) -> Unit, onDisconnect: () -> Unit) {
    val parts = path.split('/').filter { it.isNotEmpty() }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = { onNavigate("") }) { Text("Card") }
        parts.forEachIndexed { i, p ->
            Text("›", color = MaterialTheme.colorScheme.outline)
            TextButton(onClick = { onNavigate(parts.take(i + 1).joinToString("/")) }) { Text(p) }
        }
        Spacer(Modifier.weight(1f))
        TooltipIconButton("Disconnect from card", onClick = onDisconnect) { Icon(Icons.Default.LinkOff, "Disconnect from card") }
    }
}

@Composable
private fun FilterRow(current: TypeFilter, rawSupported: Boolean, onSelect: (TypeFilter) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TypeFilter.entries.filter { rawSupported || it != TypeFilter.RAW }.forEach { f ->
            FilterChip(selected = f == current, onClick = { onSelect(f) }, label = { Text(f.label) })
        }
    }
}

@Composable
private fun SortMenu(current: SortOrder, onSelect: (SortOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TooltipIconButton("Sort order", onClick = { open = true }) { Icon(Icons.Default.Sort, "Sort order") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortOrder.entries.forEach { o ->
                DropdownMenuItem(
                    text = { Text(o.label) },
                    leadingIcon = { RadioButton(selected = o == current, onClick = null) },
                    onClick = { onSelect(o); open = false },
                )
            }
        }
    }
}

@Composable
private fun OverflowMenu(s: CameraUiState, vm: CameraViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        TooltipIconButton("More actions", onClick = { open = true }) { Icon(Icons.Default.MoreVert, "More actions") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Import all eligible in folder (${s.eligibleCount})") },
                enabled = s.eligibleCount > 0,
                onClick = { vm.importAllEligible(); open = false },
            )
            DropdownMenuItem(text = { Text("Select all") }, onClick = { vm.selectAllVisible(); open = false })
            DropdownMenuItem(text = { Text("Disconnect") }, onClick = { vm.disconnect(); open = false })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteGrid(s: CameraUiState, vm: CameraViewModel) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(110.dp),
        contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 96.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(s.items, key = { it.entry.path }, span = { if (it.entry.isDirectory) GridItemSpan(maxLineSpan) else GridItemSpan(1) }) { item ->
            if (item.entry.isDirectory) {
                FolderRow(item, onClick = { vm.open(item.entry) })
            } else {
                val selected = item.entry.path in s.selection
                Column(
                    Modifier
                        .clip(MaterialTheme.shapes.small)
                        .combinedClickable(
                            onClick = { if (s.selection.isNotEmpty()) vm.toggleSelect(item.entry) else vm.tap(item) },
                            onLongClick = { vm.toggleSelect(item.entry) },
                            onClickLabel = when {
                                s.selection.isNotEmpty() -> "Toggle selection"
                                item.status == RemoteStatus.IMPORTED || item.status == RemoteStatus.ON_PHONE_ONLY -> "Open in Gallery"
                                else -> "Preview from card"
                            },
                            onLongClickLabel = "Select",
                        )
                        .semantics { this.selected = selected; contentDescription = describe(item) },
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Thumb(item, vm.rotations, Modifier.fillMaxSize())
                        StatusBadge(item.status, Modifier.align(Alignment.TopEnd).padding(4.dp))
                        if (selected) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
                            Icon(Icons.Default.CheckCircle, null, Modifier.align(Alignment.TopStart).padding(4.dp), tint = Color.White)
                        }
                    }
                    Text(item.entry.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp, start = 2.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteList(s: CameraUiState, vm: CameraViewModel) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        items(s.items, key = { it.entry.path }) { item ->
            if (item.entry.isDirectory) {
                FolderRow(item, onClick = { vm.open(item.entry) })
            } else {
                val selected = item.entry.path in s.selection
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .combinedClickable(
                            onClick = { if (s.selection.isNotEmpty()) vm.toggleSelect(item.entry) else vm.tap(item) },
                            onLongClick = { vm.toggleSelect(item.entry) },
                            onClickLabel = when {
                                s.selection.isNotEmpty() -> "Toggle selection"
                                item.status == RemoteStatus.IMPORTED || item.status == RemoteStatus.ON_PHONE_ONLY -> "Open in Gallery"
                                else -> "Preview from card"
                            },
                            onLongClickLabel = "Select",
                        )
                        .semantics { this.selected = selected }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(56.dp, 42.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Thumb(item, vm.rotations, Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.entry.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (item.status == RemoteStatus.ON_PHONE_ONLY) "On phone · deleted from camera · ${Format.dateTime(item.entry.modifiedAt)}"
                            else "${Format.bytes(item.entry.sizeBytes)} · ${Format.dateTime(item.entry.modifiedAt)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StatusBadge(item.status)
                }
            }
        }
    }
}

@Composable
private fun FolderRow(item: RemoteItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
            .combinedClickableCompat(onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Text(item.entry.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(Format.dateTime(item.entry.modifiedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick, onClickLabel = "Open folder")

@Composable
private fun Thumb(item: RemoteItem, rotations: ThumbnailRotations, modifier: Modifier) {
    if (item.localUri != null) {
        // Deleted in the camera: show the phone's copy (Coil applies its EXIF orientation).
        AsyncImage(model = item.localUri.toUri(), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    } else if (item.thumbnailUrl != null) {
        CardThumbnail(item, rotations, ContentScale.Crop, modifier)
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (item.entry.kind == FileKind.VIDEO) Icons.Default.Videocam else Icons.Default.Image, null,
                    tint = MaterialTheme.colorScheme.outline)
                Text(FileKind.extensionOf(item.entry.name).uppercase(), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
private fun StatusBadge(status: RemoteStatus, modifier: Modifier = Modifier) {
    when (status) {
        RemoteStatus.IMPORTED -> Icon(Icons.Default.CheckCircle, "Imported", modifier.size(20.dp).background(Color.White, CircleShape), tint = StatusColors.imported)
        RemoteStatus.QUEUED -> Icon(Icons.Default.Schedule, "Queued", modifier.size(20.dp).background(Color.White, CircleShape), tint = StatusColors.pending)
        // Grey, hollow tick: it was imported, but the phone no longer has it.
        RemoteStatus.DELETED_LOCALLY -> Icon(Icons.Outlined.CheckCircle, "Deleted from phone", modifier.size(20.dp).background(Color.White, CircleShape), tint = Color.Gray)
        // Not a tick: the photo is no longer in sync with the camera, only the phone has it.
        RemoteStatus.ON_PHONE_ONLY -> PhoneOnlyBadge(modifier)
        RemoteStatus.NONE -> Unit
    }
}

private fun describe(item: RemoteItem): String {
    val status = when (item.status) {
        RemoteStatus.IMPORTED -> "imported"
        RemoteStatus.QUEUED -> "queued"
        RemoteStatus.DELETED_LOCALLY -> "imported earlier, deleted from phone"
        RemoteStatus.ON_PHONE_ONLY -> "on phone only, deleted from camera"
        RemoteStatus.NONE -> "not imported"
    }
    return "${item.entry.name}, ${Format.bytes(item.entry.sizeBytes)}, ${Format.dateTime(item.entry.modifiedAt)}, $status"
}

@Composable
private fun PolicyDialog(onChoose: (InitialPolicy?) -> Unit) {
    var choice by remember { mutableStateOf(InitialPolicy.NEW_ONLY) }
    AlertDialog(
        onDismissRequest = { onChoose(null) },
        title = { Text("New card: existing photos?") },
        text = {
            Column {
                Text("This card already has photos. What should ezSync do with them?", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                InitialPolicy.entries.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                            .toggleable(value = choice == p, onValueChange = { choice = p })
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(selected = choice == p, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(p.label, style = MaterialTheme.typography.titleSmall)
                            Text(p.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onChoose(choice) }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { onChoose(null) }) { Text("Later") } },
    )
}
