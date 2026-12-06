package io.github.mrjohn6774.ezsync.ui.live

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.mrjohn6774.ezsync.core.network.ConnectionState
import io.github.mrjohn6774.ezsync.core.storage.ExifSummary
import io.github.mrjohn6774.ezsync.core.storage.Histogram
import io.github.mrjohn6774.ezsync.ui.common.Format
import io.github.mrjohn6774.ezsync.ui.common.PhoneOnlyBadge
import io.github.mrjohn6774.ezsync.ui.common.StatusPill
import io.github.mrjohn6774.ezsync.ui.common.ZoomableImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LiveScreen(vm: LiveViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var showInfo by rememberSaveable { mutableStateOf(true) }
    var showHistogram by rememberSaveable { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    val pager = rememberPagerState { s.recent.size }
    val strip = rememberLazyListState()

    // Optional screen-awake mode while this screen is visible.
    DisposableEffect(s.settings.keepScreenOn) {
        view.keepScreenOn = s.settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    // "Always show the latest shot" (FR-06 auto-presentation): follow the newest photo whenever it
    // changes, when the screen opens and when the option is switched on. Keyed on the newest photo
    // itself, not on the import event: the event arrives before the list holds the new photo, and
    // the pager then keeps its place on the previous one.
    val newestId = s.recent.firstOrNull()?.id
    LaunchedEffect(newestId, s.settings.autoShowNew) {
        if (s.settings.autoShowNew && newestId != null) {
            pager.scrollToPage(0)
            strip.scrollToItem(0)
        }
    }
    LaunchedEffect(pager.currentPage) { if (s.recent.isNotEmpty()) strip.animateScrollToItem(pager.currentPage) }

    val syncing = s.engine.running && s.engine.autoSync
    val current = s.recent.getOrNull(pager.currentPage)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (s.recent.isEmpty()) {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.PhotoCamera, null, Modifier.size(64.dp), tint = Color.Gray)
                Spacer(Modifier.height(12.dp))
                Text(if (syncing) "Waiting for the next shot…" else "Start sync, then shoot.", color = Color.White,
                    style = MaterialTheme.typography.titleMedium)
                Text("New JPEGs appear here automatically.", color = Color.Gray, style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            HorizontalPager(
                state = pager,
                key = { s.recent[it].id },
                userScrollEnabled = !zoomed,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val f = s.recent[page]
                ZoomableImage(
                    model = f.localUri.toUri(),
                    contentDescription = "${f.originalFilename}, captured ${Format.dateTime(f.capturedAt)}" +
                        if (f.id in s.phoneOnly) ", on phone only, deleted from camera" else "",
                    onZoomChanged = { if (page == pager.currentPage) zoomed = it },
                )
            }
        }

        // Top status overlay.
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                .statusBarsPadding()
                .padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusPill(s.connection, s.engine)
                Spacer(Modifier.width(8.dp))
                Text(s.profileName.orEmpty(), color = Color.White, style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                // Labelled and always visible, so it is clear why the view moves to each new shot.
                FilterChip(
                    selected = s.settings.autoShowNew,
                    onClick = { vm.setAutoShow(!s.settings.autoShowNew) },
                    label = { Text("Follow latest") },
                    leadingIcon = { Icon(if (s.settings.autoShowNew) Icons.Default.Check else Icons.Default.NewReleases, null, Modifier.size(18.dp)) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color.Black.copy(alpha = 0.4f), labelColor = Color.White, iconColor = Color.White,
                        selectedContainerColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.semantics {
                        contentDescription = "Follow latest shot: ${if (s.settings.autoShowNew) "on" else "off"}"
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            val stats = buildList {
                add("${s.engine.importedThisSession} this session")
                add("${s.pending} pending")
                s.progress?.let { add(Format.speed(it.bytesPerSecond)) }
                s.engine.lastImported?.let { add("last ${it.originalFilename}") }
            }.joinToString("  ·  ")
            Text(stats, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall)
            s.progress?.let { p ->
                Spacer(Modifier.height(6.dp))
                Text("${p.filename}  ${Format.bytes(p.bytes)} / ${Format.bytes(p.total)}  ·  ${Format.duration(p.etaSeconds)} left",
                    color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
                val fraction = p.fraction
                if (fraction != null) LinearProgressIndicator(progress = { fraction }, Modifier.fillMaxWidth().padding(top = 4.dp))
                else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            if (s.connection is ConnectionState.Reconnecting || s.connection is ConnectionState.ConnectionLost) {
                Text("Camera unreachable — wake it or move closer. Queued photos are kept.",
                    color = Color(0xFFFFC107), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
        }

        if (showHistogram && current != null) {
            val hist by produceState<Histogram?>(null, current.localUri) {
                value = withContext(Dispatchers.Default) { Histogram.compute(context, current.localUri.toUri()) }
            }
            hist?.let {
                HistogramView(it, Modifier.align(Alignment.TopEnd).padding(top = 110.dp, end = 12.dp).size(160.dp, 90.dp))
            }
        }

        // Bottom: EXIF line, filmstrip, controls.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                .padding(top = 24.dp, bottom = 8.dp),
        ) {
            // Only local-only copies get a marker; photos still on the card need none.
            if (current != null && current.id in s.phoneOnly) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    PhoneOnlyBadge(size = 18.dp, description = null)
                    Spacer(Modifier.width(6.dp))
                    Text("On phone only · deleted from camera", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (showInfo && current != null) {
                val exif by produceState<ExifSummary?>(null, current.localUri) {
                    value = withContext(Dispatchers.IO) { ExifSummary.read(context, current.localUri.toUri()) }
                }
                Text(
                    listOfNotNull(current.originalFilename, exif?.exposureLine?.takeIf { it.isNotBlank() }).joinToString("   "),
                    color = Color.White, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            if (s.recent.size > 1) {
                LazyRow(state = strip, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(s.recent, key = { _, f -> f.id }) { i, f ->
                        val phoneOnly = f.id in s.phoneOnly
                        Box {
                            AsyncImage(
                                model = f.localUri.toUri(),
                                contentDescription = "Show ${f.originalFilename}" + if (phoneOnly) ", on phone only, deleted from camera" else "",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(56.dp).clip(MaterialTheme.shapes.extraSmall)
                                    .then(if (i == pager.currentPage) Modifier.border(2.dp, Color.White, MaterialTheme.shapes.extraSmall) else Modifier)
                                    .clickable { scope.launch { pager.animateScrollToPage(i) } },
                            )
                            if (phoneOnly) PhoneOnlyBadge(Modifier.align(Alignment.TopEnd).padding(2.dp), size = 16.dp, description = null)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { if (syncing) vm.stopSync() else vm.startSync() },
                    colors = if (syncing) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
                ) {
                    Icon(if (syncing) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (syncing) "Stop" else "Start sync")
                }
                Spacer(Modifier.weight(1f))
                Toggle(showInfo, { showInfo = it }, Icons.Default.Info, "Show exposure info")
                Toggle(showHistogram, { showHistogram = it }, Icons.Default.BarChart, "Show histogram")
                Toggle(s.settings.keepScreenOn, vm::setKeepScreenOn, Icons.Default.LightMode, "Keep screen awake")
                Toggle(s.settings.soundOnImport, vm::setSound, Icons.Default.NotificationsActive, "Sound after each import")
            }
        }
    }
}

/** Icon-only toggle; long-press shows what it does and whether it is on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    val description = "$label: ${if (checked) "on" else "off"}"
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(description) } },
        state = rememberTooltipState(),
    ) {
        IconToggleButton(
            checked = checked, onCheckedChange = onChange,
            modifier = Modifier.semantics { contentDescription = description },
        ) {
            Icon(icon, null, tint = if (checked) MaterialTheme.colorScheme.primary else Color.Gray)
        }
    }
}

@Composable
private fun HistogramView(h: Histogram, modifier: Modifier) {
    Canvas(modifier.background(Color.Black.copy(alpha = 0.55f), MaterialTheme.shapes.small).padding(4.dp)
        .semantics { contentDescription = "Histogram" }) {
        val max = (h.luma.max().coerceAtLeast(1)).toFloat()
        drawChannel(h.red, max, Color(0x99FF5252))
        drawChannel(h.green, max, Color(0x9969F0AE))
        drawChannel(h.blue, max, Color(0x99448AFF))
        drawChannel(h.luma, max, Color(0xCCFFFFFF))
    }
}

private fun DrawScope.drawChannel(bins: IntArray, max: Float, color: Color) {
    val path = Path().apply {
        moveTo(0f, size.height)
        for (i in 0..255) {
            val x = i / 255f * size.width
            val y = size.height - (bins[i] / max).coerceAtMost(1f) * size.height
            lineTo(x, y)
        }
        lineTo(size.width, size.height)
        close()
    }
    drawPath(path, color)
    drawLine(Color.White.copy(alpha = 0.2f), Offset(0f, size.height), Offset(size.width, size.height))
}
