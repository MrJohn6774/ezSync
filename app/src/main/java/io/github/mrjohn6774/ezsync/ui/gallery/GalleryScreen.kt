package io.github.mrjohn6774.ezsync.ui.gallery

import io.github.mrjohn6774.ezsync.ui.common.TooltipIconButton
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.mrjohn6774.ezsync.core.database.ImportedFile
import io.github.mrjohn6774.ezsync.core.storage.ExifSummary
import io.github.mrjohn6774.ezsync.ui.common.EmptyState
import io.github.mrjohn6774.ezsync.ui.common.Format
import io.github.mrjohn6774.ezsync.ui.common.ZoomableImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    vm: GalleryViewModel,
    /** Imported-file id to open in the viewer (from the Camera page), or null. */
    openRequest: String? = null,
    onOpenRequestHandled: () -> Unit = {},
    /** Where Back from a viewer opened by [openRequest] goes (the Camera page). */
    onReturn: () -> Unit = {},
) {
    val s by vm.state.collectAsStateWithLifecycle()
    var viewerIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var returnOnClose by rememberSaveable { mutableStateOf(false) }

    // Open the requested photo once the list is loaded and unfiltered. Keyed on the list too: a photo
    // imported moments ago may only appear in the next database emission.
    LaunchedEffect(openRequest, s.loaded, s.cameraFilter, s.all) {
        val id = openRequest ?: return@LaunchedEffect
        if (!s.loaded) return@LaunchedEffect
        if (s.cameraFilter != null) { vm.setCameraFilter(null); return@LaunchedEffect }
        val index = s.all.indexOfFirst { it.id == id }
        if (index >= 0) {
            viewerIndex = index
            returnOnClose = true
            onOpenRequestHandled()
        }
    }
    val closeViewer = {
        viewerIndex = null
        if (returnOnClose) { returnOnClose = false; onReturn() }
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() } }

    // The last photo was deleted (here or in another app) while the viewer was open: close it, so
    // it doesn't pop open again when the next photo is imported.
    if (viewerIndex != null && s.loaded && s.all.isEmpty()) {
        LaunchedEffect(Unit) { viewerIndex = null }
    }

    viewerIndex?.let { start ->
        if (s.all.isNotEmpty()) {
            BackHandler(onBack = closeViewer)
            Viewer(s.all, start.coerceIn(0, s.all.lastIndex), vm, s.cardConnected, onClose = closeViewer)
            return
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Gallery") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GroupBy.entries.forEach { g -> FilterChip(selected = s.groupBy == g, onClick = { vm.setGroupBy(g) }, label = { Text("By ${g.label.lowercase()}") }) }
                if (s.profiles.size > 1) {
                    FilterChip(selected = s.cameraFilter == null, onClick = { vm.setCameraFilter(null) }, label = { Text("All cameras") })
                    s.profiles.forEach { p ->
                        FilterChip(selected = s.cameraFilter == p.id, onClick = { vm.setCameraFilter(p.id) }, label = { Text(p.displayName) })
                    }
                }
            }
            if (s.all.isEmpty()) {
                EmptyState(Icons.Default.PhotoLibrary, "No imported photos yet", body = "Photos you import from the card appear here, even when the camera is off.")
            } else {
                val index = remember(s.all) { s.all.withIndex().associate { it.value.id to it.index } }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(104.dp),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    s.groups.forEach { g ->
                        item(key = "h_${g.title}", span = { GridItemSpan(maxLineSpan) }) {
                            Text("${g.title}  ·  ${g.files.size}", style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp, start = 4.dp))
                        }
                        items(g.files, key = { it.id }) { f ->
                            AsyncImage(
                                model = f.localUri.toUri(),
                                contentDescription = "${f.originalFilename}, ${Format.dateTime(f.capturedAt)}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable(onClickLabel = "Open") { viewerIndex = index[f.id] },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Viewer(files: List<ImportedFile>, start: Int, vm: GalleryViewModel, cardConnected: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The pager evaluates its page count and keys outside composition, from whatever list each
    // lambda captured. Both read this one state so they always agree, and every index below
    // tolerates a page number left over from before a delete shrank the list.
    val pages by rememberUpdatedState(files)
    val pager = rememberPagerState(initialPage = start) { pages.size }
    var zoomed by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // After a delete the list shrinks before the pager re-measures, so currentPage can point past
    // the end for one frame. Clamp it rather than bailing out: returning early here would also stop
    // the pager from being laid out, so it would never correct itself and the screen stayed blank.
    val current = files[pager.currentPage.coerceIn(0, files.lastIndex)]
    val exists by produceState(true, current.id) { value = vm.exists(current) }

    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) vm.markDeleted(current)
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.6f),
                    titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
                title = { Text(current.originalFilename, style = MaterialTheme.typography.titleMedium) },
                navigationIcon = { TooltipIconButton("Back to gallery", onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to gallery") } },
                actions = {
                    if (exists) {
                        TooltipIconButton("Share", onClick = {
                            val send = Intent(Intent.ACTION_SEND).setType(current.mimeType)
                                .putExtra(Intent.EXTRA_STREAM, current.localUri.toUri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(Intent.createChooser(send, "Share photo"))
                        }) { Icon(Icons.Default.Share, "Share") }
                        TooltipIconButton("Open in editor", onClick = {
                            val edit = Intent(Intent.ACTION_EDIT).setDataAndType(current.localUri.toUri(), current.mimeType)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                            runCatching { context.startActivity(Intent.createChooser(edit, "Edit with")) }
                        }) { Icon(Icons.Default.Edit, "Open in editor") }
                        TooltipIconButton("Photo information", onClick = { showInfo = true }) { Icon(Icons.Default.Info, "Photo information") }
                        TooltipIconButton("Delete local copy", onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Delete local copy") }
                    } else if (cardConnected) {
                        TooltipIconButton("Re-download from card", onClick = { vm.redownload(current) }) { Icon(Icons.Default.CloudDownload, "Re-download from card") }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            HorizontalPager(state = pager, key = { pages.getOrNull(it)?.id ?: "gone-$it" }, userScrollEnabled = !zoomed) { page ->
                val file = pages.getOrNull(page) ?: return@HorizontalPager
                ZoomableImage(file.localUri.toUri(), file.originalFilename,
                    onZoomChanged = { if (page == pager.currentPage) zoomed = it })
            }
            if (!exists) {
                Text(
                    if (cardConnected) "The local file is missing. Tap the download icon to fetch it again." else "The local file is missing. Connect to the card to download it again.",
                    color = Color.White, modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
            }
        }
    }

    if (showInfo) {
        val exif by produceState<ExifSummary?>(null, current.id) {
            value = withContext(Dispatchers.IO) { ExifSummary.read(context, current.localUri.toUri()) }
        }
        ModalBottomSheet(onDismissRequest = { showInfo = false }) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
                Text(current.originalFilename, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                val rows = (exif?.rows().orEmpty()) + listOf(
                    "Saved to" to (current.relativePath ?: "—"),
                    "Size" to Format.bytes(current.sizeBytes),
                    "Imported" to Format.dateTime(current.importedAt),
                    "SHA-256" to current.sha256.take(16) + "…",
                )
                rows.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(k, Modifier.width(130.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(v)
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete local copy?") },
            text = { Text("${current.originalFilename} will be removed from this phone. The original on the camera card is not touched, and ezSync won't import it again automatically.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        if (!vm.deleteLocal(current) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            val pi = MediaStore.createDeleteRequest(context.contentResolver, listOf(current.localUri.toUri()))
                            deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                        }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
