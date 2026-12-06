package io.github.mrjohn6774.ezsync.core.protocol.ezshare

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import io.github.mrjohn6774.ezsync.core.model.CardCapabilities
import io.github.mrjohn6774.ezsync.core.model.DirectoryListing
import io.github.mrjohn6774.ezsync.core.model.FileKind
import io.github.mrjohn6774.ezsync.core.model.ProtocolType
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.network.await
import io.github.mrjohn6774.ezsync.core.network.readPage
import io.github.mrjohn6774.ezsync.core.protocol.CardClient
import io.github.mrjohn6774.ezsync.core.protocol.CardHttpException
import io.github.mrjohn6774.ezsync.core.protocol.CardPaths
import io.github.mrjohn6774.ezsync.core.protocol.ProbeResult
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * Adapter for ez Share firmware exposing `GET /dir?dir=A:` HTML listings.
 *
 * Thumbnails: the same firmware also serves `thumbnail?fname=<name>&fdir=<folder>` (seen in its
 * photo gallery page). They are enabled when `/photo` contains such links. An empty card's gallery
 * has none, so "no links" only counts once a listing shows the card has photos; until then
 * support is unknown and `/photo` is checked again.
 */
class EzShareDirectoryClient(
    private val http: OkHttpClient,
    private val baseUrl: HttpUrl,
) : CardClient {
    override val protocol = ProtocolType.EZSHARE_DIRECTORY

    @Volatile private var capabilities = CardCapabilities(
        directoryBrowsing = true,
        rawDiscovery = true,
        rawDownload = true,
        videoDownload = true,
        exactFileSize = false, // listing sizes are rounded to KB
        remoteTimestamps = true,
    )

    override fun getCapabilities() = capabilities

    /** True/false once known; null while the card had no photos to show in its gallery. */
    @Volatile private var thumbnailSupport: Boolean? = null

    override suspend fun probe(): ProbeResult = withContext(Dispatchers.IO) {
        val root = listDirectory(null) // throws UnrecognizedResponseException if not a listing
        val notes = mutableListOf("Root listing: ${root.entries.size} entries")
        val hasDcim = root.entries.any { it.isDirectory && it.path.equals("DCIM", ignoreCase = true) }
        if (!hasDcim) notes += "No DCIM folder on card"

        thumbnailSupport = checkGallery()
        when (thumbnailSupport) {
            true -> notes += "Thumbnail endpoint present"
            null -> notes += "Thumbnails: unknown until the card has photos"
            false -> Unit
        }

        val version = runCatching {
            val body = get(baseUrl.newBuilder().encodedPath("/client").addQueryParameter("command", "version").build()).readPage()
            Regex("<version>([^<]{1,200})</version>").find(body)?.groupValues?.get(1)?.trim()
        }.getOrNull()

        capabilities = capabilities.copy(thumbnails = thumbnailSupport == true)
        return@withContext ProbeResult(protocol, capabilities, version, notes)
    }

    override suspend fun listDirectory(path: String?): DirectoryListing = withContext(Dispatchers.IO) {
        val url = baseUrl.newBuilder()
            .encodedPath("/dir")
            .encodedQuery("dir=" + CardPaths.toEncodedDosQuery(path))
            .build()
        val html = get(url).readPage()
        val listing = EzShareDirectoryParser.parse(html, url, path.orEmpty())
        if (thumbnailSupport == null && listing.entries.any { !it.isDirectory && (it.kind == FileKind.JPEG || it.kind == FileKind.RAW) }) {
            // The card has photos now, so its gallery would link their thumbnails if it can.
            checkGallery(hasPhotos = true)?.let { known ->
                thumbnailSupport = known
                capabilities = capabilities.copy(thumbnails = known)
            }
        }
        return@withContext listing
    }

    /**
     * Looks for thumbnail links on the gallery page. Null when that can't tell: the page couldn't be
     * read (try again later), or it has no links and the card may simply have no photos yet.
     */
    private suspend fun checkGallery(hasPhotos: Boolean = false): Boolean? {
        val page = try {
            get(baseUrl.newBuilder().encodedPath("/photo").build()).readPage()
        } catch (e: CardHttpException) {
            return false // no gallery page: this firmware has no thumbnails
        } catch (e: IOException) {
            return null
        }
        return when {
            page.contains("thumbnail?") -> true
            hasPhotos -> false
            else -> null
        }
    }

    override suspend fun listCameraFolders(): List<RemoteEntry> = withContext(Dispatchers.IO) {
        val root = listDirectory(null)
        val dcim = root.entries.firstOrNull { it.isDirectory && it.path.equals("DCIM", ignoreCase = true) }
            ?: return@withContext emptyList()
        return@withContext listDirectory(dcim.path).entries.filter { it.isDirectory }
    }

    override fun thumbnailUrl(file: RemoteEntry): String? {
        if (!capabilities.thumbnails || file.isDirectory) return null
        val folder = file.parentName.ifEmpty { return null }
        return baseUrl.newBuilder()
            .encodedPath("/thumbnail")
            .addQueryParameter("fname", file.path.substringAfterLast('/'))
            .addQueryParameter("fdir", folder)
            .addQueryParameter("ftype", "0")
            .build().toString()
    }

    override suspend fun download(file: RemoteEntry, rangeStart: Long, rangeEnd: Long?): Response = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(file.url).get()
        if (rangeStart > 0 || rangeEnd != null) builder.header("Range", "bytes=$rangeStart-${rangeEnd ?: ""}")
        // A bounded read leaves the rest of the file unsent; on a kept-alive connection the
        // LZ1801 then answers the next download ~3 s late. A fresh connection avoids that.
        if (rangeEnd != null) builder.header("Connection", "close")
        val response = http.newCall(builder.build()).await()
        if (!response.isSuccessful) {
            response.close()
            throw CardHttpException(response.code, file.url)
        }
        return@withContext response
    }

    override fun close() = Unit

    private suspend fun get(url: HttpUrl): Response {
        val response = http.newCall(Request.Builder().url(url).get().build()).await()
        if (!response.isSuccessful) {
            response.close()
            throw CardHttpException(response.code, url.toString())
        }
        return response
    }
}

internal fun IOException.isNotFound() = this is CardHttpException && code == 404
