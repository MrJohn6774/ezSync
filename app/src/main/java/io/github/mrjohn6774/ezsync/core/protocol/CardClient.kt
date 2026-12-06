package io.github.mrjohn6774.ezsync.core.protocol

import io.github.mrjohn6774.ezsync.core.model.CardCapabilities
import io.github.mrjohn6774.ezsync.core.model.DirectoryListing
import io.github.mrjohn6774.ezsync.core.model.ProtocolType
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import okhttp3.Response
import java.io.IOException

/**
 * Read-only access to a Wi-Fi SD card. Implementations must never issue requests that modify the
 * card (delete, upload, format, configuration). All functions are cancellable suspend functions.
 */
interface CardClient {
    val protocol: ProtocolType

    /** Confirms the card answers with a response this adapter understands. */
    suspend fun probe(): ProbeResult

    fun getCapabilities(): CardCapabilities

    /** Lists one directory. `null` lists the card root. */
    suspend fun listDirectory(path: String?): DirectoryListing

    /** Lists sub-directories of DCIM (camera folders). */
    suspend fun listCameraFolders(): List<RemoteEntry>

    /** All media files below DCIM, walking every camera folder. */
    suspend fun listMedia(): List<RemoteEntry> =
        listCameraFolders().flatMap { listDirectory(it.path).entries.filterNot { e -> e.isDirectory } }

    /** URL of a small preview image, or null when the firmware does not provide one for [file]. */
    fun thumbnailUrl(file: RemoteEntry): String?

    /**
     * Starts downloading [file]. The caller owns the returned [Response] and must close it.
     * [rangeStart] > 0 or a [rangeEnd] (inclusive) requests a partial response; callers must check
     * for HTTP 206, and must not rely on [rangeEnd] being honoured.
     */
    suspend fun download(file: RemoteEntry, rangeStart: Long = 0, rangeEnd: Long? = null): Response

    fun close()
}

data class ProbeResult(
    val protocol: ProtocolType,
    val capabilities: CardCapabilities,
    val firmwareVersion: String? = null,
    val notes: List<String> = emptyList(),
)

/** The card answered, but not in a format this adapter recognises. */
class UnrecognizedResponseException(message: String, val sample: String? = null) : IOException(message)

/** HTTP status other than the expected one. */
class CardHttpException(val code: Int, val url: String, message: String = "HTTP $code for $url") : IOException(message)

/** A request targeted a host other than the confirmed card. */
class DestinationRejectedException(host: String) : IOException("Refusing request to non-card host '$host'")
