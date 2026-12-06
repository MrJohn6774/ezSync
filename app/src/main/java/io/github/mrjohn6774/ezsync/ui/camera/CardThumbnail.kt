package io.github.mrjohn6774.ezsync.ui.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import io.github.mrjohn6774.ezsync.core.protocol.ThumbnailRotations

/**
 * A card thumbnail turned the right way up. The thumbnail shows at once; the rotation (see
 * [ThumbnailRotations]) takes about a second per photo the first time, so a portrait shot turns
 * upright when it arrives rather than every tile waiting for it.
 */
@Composable
fun CardThumbnail(
    item: RemoteItem,
    rotations: ThumbnailRotations,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    val url = item.thumbnailUrl ?: return
    val entry = item.entry
    var degrees by remember(entry.url, entry.sizeBytes, entry.modifiedAt) { mutableStateOf(rotations.known(entry)) }
    if (degrees == null) {
        LaunchedEffect(entry.url, entry.sizeBytes, entry.modifiedAt) { degrees = rotations.load(entry) }
    }
    val context = LocalContext.current
    val turn = degrees ?: 0
    val request = remember(url, turn) {
        ImageRequest.Builder(context).data(url).apply {
            if (turn != 0) {
                transformations(RotateTransformation(turn))
                placeholderMemoryCacheKey(url) // keep showing the unrotated image while re-decoding
            }
        }.build()
    }
    AsyncImage(request, contentDescription = null, contentScale = contentScale, modifier = modifier)
}

/** Rotates the decoded image clockwise by [degrees] (a multiple of 90). */
class RotateTransformation(private val degrees: Int) : Transformation() {
    override val cacheKey: String = "rotate-$degrees"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap =
        Bitmap.createBitmap(input, 0, 0, input.width, input.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
}
