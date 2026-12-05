package io.github.mrjohn6774.ezsync.core.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import io.github.mrjohn6774.ezsync.core.model.FileKind
import java.io.IOException
import java.io.OutputStream

class InsufficientStorageException(message: String) : IOException(message)

/**
 * Writes imports through MediaStore (FR-08). Items are inserted with IS_PENDING=1 so gallery apps
 * never see partial files, and only published after verification. JPEGs go to the Images
 * collection under `Pictures/ezSync/...`; RAW and video go to Downloads under `Download/ezSync/...`
 * because the Images/Video collections don't reliably accept those formats.
 *
 * MediaStore renames on a name clash ("X (1).JPG"), so existing photos are never overwritten.
 */
class MediaStorePublisher(context: Context) {
    private val resolver: ContentResolver = context.contentResolver

    data class Pending(val uri: Uri, val relativePath: String)

    data class Published(val uri: Uri, val displayName: String, val relativePath: String)

    fun collectionRoot(kind: FileKind): String = when (kind) {
        FileKind.JPEG -> "${Environment.DIRECTORY_PICTURES}/$APP_FOLDER"
        else -> "${Environment.DIRECTORY_DOWNLOADS}/$APP_FOLDER"
    }

    fun createPending(displayName: String, mimeType: String, kind: FileKind, relativePath: String, takenAt: Long?): Pending {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, FileNames.sanitizeFileName(displayName))
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (kind == FileKind.JPEG && takenAt != null) put(MediaStore.Images.Media.DATE_TAKEN, takenAt)
        }
        val uri = resolver.insert(collectionFor(kind), values)
            ?: throw IOException("MediaStore refused to create $relativePath$displayName")
        return Pending(uri, relativePath)
    }

    fun openOutput(uri: Uri): OutputStream =
        resolver.openOutputStream(uri, "w") ?: throw IOException("Cannot open $uri for writing")

    fun publish(uri: Uri): Published {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        if (resolver.update(uri, values, null, null) != 1) throw IOException("Could not publish $uri")
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)
            ?.use { c ->
                if (c.moveToFirst()) return Published(uri, c.getString(0), c.getString(1))
            }
        return Published(uri, "", "")
    }

    fun delete(uri: Uri) {
        runCatching { resolver.delete(uri, null, null) }
    }

    fun exists(uri: Uri): Boolean = runCatching {
        resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 } ?: false
    }.getOrDefault(false)

    /** Fails early instead of filling the disk. Margin keeps the phone usable. */
    fun ensureSpace(bytesNeeded: Long?) {
        val stat = StatFs(Environment.getExternalStorageDirectory().path)
        val needed = (bytesNeeded ?: 0L) + SPACE_MARGIN
        if (stat.availableBytes < needed) {
            throw InsufficientStorageException("Not enough storage: ${stat.availableBytes / 1_048_576} MB free")
        }
    }

    private fun collectionFor(kind: FileKind): Uri = when (kind) {
        FileKind.JPEG -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }

    companion object {
        const val APP_FOLDER = "ezSync"
        private const val SPACE_MARGIN = 200L * 1024 * 1024
    }
}
