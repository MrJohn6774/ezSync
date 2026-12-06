package io.github.mrjohn6774.ezsync.core.protocol.ezshare

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import io.github.mrjohn6774.ezsync.core.model.CardCapabilities
import io.github.mrjohn6774.ezsync.core.model.DirectoryListing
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
 * photo gallery page). That is only enabled when the probe finds such links on `/photo?`.
 */
class EzShareDirectoryClient(
    private val http: OkHttpClient,
    private val baseUrl: HttpUrl,
) : CardClient {
    override val protocol = ProtocolType.EZSHARE_DIRECTORY

    private var capabilities = CardCapabilities(
        directoryBrowsing = true,
        rawDiscovery = true,
        rawDownload = true,
        videoDownload = true,
        exactFileSize = false, // listing sizes are rounded to KB
        remoteTimestamps = true,
    )

    override fun getCapabilities() = capabilities

    override suspend fun probe(): ProbeResult = withContext(Dispatchers.IO) {
        val root = listDirectory(null) // throws UnrecognizedResponseException if not a listing
        val notes = mutableListOf("Root listing: ${root.entries.size} entries")
        val hasDcim = root.entries.any { it.isDirectory && it.path.equals("DCIM", ignoreCase = true) }
        if (!hasDcim) notes += "No DCIM folder on card"

        val thumbs = runCatching {
            get(baseUrl.newBuilder().encodedPath("/photo").build()).readPage().contains("thumbnail?")
        }.getOrDefault(false)
        if (thumbs) notes += "Thumbnail endpoint present"

        val version = runCatching {
            val body = get(baseUrl.newBuilder().encodedPath("/client").addQueryParameter("command", "version").build()).readPage()
            Regex("<version>([^<]{1,200})</version>").find(body)?.groupValues?.get(1)?.trim()
        }.getOrNull()

        capabilities = capabilities.copy(thumbnails = thumbs)
        return@withContext ProbeResult(protocol, capabilities, version, notes)
    }

    override suspend fun listDirectory(path: String?): DirectoryListing = withContext(Dispatchers.IO) {
        val url = baseUrl.newBuilder()
            .encodedPath("/dir")
            .encodedQuery("dir=" + CardPaths.toEncodedDosQuery(path))
            .build()
        val html = get(url).readPage()
        return@withContext EzShareDirectoryParser.parse(html, url, path.orEmpty())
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
