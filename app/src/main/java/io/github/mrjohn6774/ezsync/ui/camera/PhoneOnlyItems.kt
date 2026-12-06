package io.github.mrjohn6774.ezsync.ui.camera

import io.github.mrjohn6774.ezsync.core.database.ImportedWithSource
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.protocol.CardPaths

/**
 * Photos imported from [folder] that are no longer on the card (deleted in the camera), shown
 * on the Camera page so the user can see they still have them. Unimported files deleted in the
 * camera simply disappear with the listing.
 *
 * A file is "gone" when nothing in [listed] has its path. Matching by path, not identity, keeps
 * one tile per name: if the camera reused a name (after formatting), the card's file is shown.
 */
internal fun phoneOnlyItems(folder: String, listed: List<RemoteEntry>, onPhone: List<ImportedWithSource>): List<RemoteItem> {
    val dir = CardPaths.normalize(folder)
    val onCard = listed.mapTo(HashSet()) { CardPaths.normalize(it.path) }
    return onPhone.mapNotNull { p ->
        val path = CardPaths.normalize(p.remotePath)
        if (path.substringBeforeLast('/', "") != dir || path in onCard) return@mapNotNull null
        val entry = RemoteEntry(
            path = p.remotePath,
            name = p.remotePath.substringAfterLast('/'),
            isDirectory = false,
            url = p.remoteDownloadUrl,
            sizeBytes = p.remoteSizeBytes,
            sizeExact = p.remoteSizeExact,
            modifiedAt = p.remoteModifiedAt,
        )
        RemoteItem(entry, RemoteStatus.ON_PHONE_ONLY, thumbnailUrl = null, localUri = p.file.localUri, localFileId = p.file.id)
    }
}
