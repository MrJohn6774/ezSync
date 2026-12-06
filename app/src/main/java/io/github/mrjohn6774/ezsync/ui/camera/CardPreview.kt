package io.github.mrjohn6774.ezsync.ui.camera

import io.github.mrjohn6774.ezsync.ui.common.TooltipIconButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import io.github.mrjohn6774.ezsync.core.model.FileKind
import io.github.mrjohn6774.ezsync.core.protocol.ThumbnailRotations
import io.github.mrjohn6774.ezsync.core.sync.TransferProgress
import io.github.mrjohn6774.ezsync.ui.common.Format
import io.github.mrjohn6774.ezsync.ui.common.ZoomableImage

/**
 * Full-screen preview of a card file that is not on the phone. JPEGs stream from the card (the
 * EXIF thumbnail is shown until the full image arrives); nothing is saved unless the user taps
 * Import. Once imported, the action becomes "Open in Gallery".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardPreview(
    item: RemoteItem,
    progress: TransferProgress?,
    rotations: ThumbnailRotations,
    onClose: () -> Unit,
    onImport: () -> Unit,
    onOpenInGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entry = item.entry
    Box(modifier.fillMaxSize().background(Color.Black)) {
        if (entry.kind == FileKind.JPEG) {
            var state by remember(entry.path) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
            // Thumbnail first: the full JPEG takes ~15 s at the card's ~1.1 MB/s.
            if (state !is AsyncImagePainter.State.Success) {
                CardThumbnail(item, rotations, ContentScale.Fit, Modifier.fillMaxSize())
            }
            ZoomableImage(entry.url, entry.name, diskCache = false, onState = { state = it })
            when (state) {
                is AsyncImagePainter.State.Error -> Hint("Couldn't load the full image from the card.", Modifier.align(Alignment.Center))
                is AsyncImagePainter.State.Success -> Unit
                else -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    LinearProgressIndicator(Modifier.width(160.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Loading from card · ${Format.bytes(entry.sizeBytes)}", color = Color.White, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (entry.kind == FileKind.VIDEO) Icons.Default.Videocam else Icons.Default.Image, null,
                    Modifier.size(72.dp), tint = Color.Gray)
                Spacer(Modifier.height(12.dp))
                Hint(
                    if (entry.kind == FileKind.VIDEO) "No preview for videos. Import it to watch it on the phone."
                    else "No preview for ${FileKind.extensionOf(entry.name).uppercase()} files. Import it to save it to the phone.",
                )
            }
        }

        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.6f),
                titleContentColor = Color.White, navigationIconContentColor = Color.White),
            title = {
                Column {
                    Text(entry.name, style = MaterialTheme.typography.titleMedium)
                    Text("On card · ${Format.bytes(entry.sizeBytes)} · ${Format.dateTime(entry.modifiedAt)}",
                        style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
                }
            },
            navigationIcon = { TooltipIconButton("Back to card", onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to card") } },
        )

        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (item.status) {
                RemoteStatus.IMPORTED, RemoteStatus.ON_PHONE_ONLY -> {
                    Text("On the phone", color = Color.White, modifier = Modifier.weight(1f))
                    Button(onClick = onOpenInGallery) { Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(6.dp)); Text("Open in Gallery") }
                }
                RemoteStatus.QUEUED -> {
                    val mine = progress?.takeIf { it.filename.equals(entry.name, ignoreCase = true) }
                    Column(Modifier.weight(1f)) {
                        Text(if (mine == null) "Waiting to import…" else "Importing… ${((mine.fraction ?: 0f) * 100).toInt()}%", color = Color.White)
                        Spacer(Modifier.height(6.dp))
                        val f = mine?.fraction
                        if (f != null) LinearProgressIndicator({ f }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                RemoteStatus.NONE, RemoteStatus.DELETED_LOCALLY -> {
                    Text(
                        if (item.status == RemoteStatus.DELETED_LOCALLY) "Deleted from the phone earlier" else "Not on the phone",
                        color = Color.White, modifier = Modifier.weight(1f),
                    )
                    Button(onClick = onImport) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(6.dp)); Text("Import") }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Color.White, textAlign = TextAlign.Center, modifier = modifier.padding(32.dp))
}
