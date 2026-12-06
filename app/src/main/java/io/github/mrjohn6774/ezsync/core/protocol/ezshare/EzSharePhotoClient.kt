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
import io.github.mrjohn6774.ezsync.core.protocol.ProbeResult
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Adapter for ez Share firmware that only exposes the photo-gallery interface (`/photo?`).
 * Used when `/dir` is unavailable. File sizes are not exposed by this interface.
 */
class EzSharePhotoClient(
    private val http: OkHttpClient,
    private val baseUrl: HttpUrl,
) : CardClient {
    override val protocol = ProtocolType.EZSHARE_PHOTO

    private var capabilities = CardCapabilities(
        directoryBrowsing = true, // camera folders only
        thumbnails = true,
        rawDiscovery = true,
        rawDownload = true,
        videoDownload = true,
        exactFileSize = false,
        remoteTimestamps = true,
    )

    override fun getCapabilities() = capabilities

    override suspend fun probe(): ProbeResult = withContext(Dispatchers.IO) {
        val page = fetchPage(baseUrl.newBuilder().encodedPath("/photo").build())
        val notes = listOf(
            "Photo gallery: current folder ${page.currentFolder}, ${page.folders.size} folders, ${page.files.size} files on first page",
        )
        capabilities = capabilities.copy(pagination = page.pageLinks.isNotEmpty())
        return@withContext ProbeResult(protocol, capabilities, null, notes)
    }

    override suspend fun listDirectory(path: String?): DirectoryListing = withContext(Dispatchers.IO) {
        val segments = path.orEmpty().split('/').filter { it.isNotEmpty() }
        return@withContext when {
            segments.isEmpty() -> DirectoryListing("", listOf(dir("DCIM")))
            segments.size == 1 -> DirectoryListing(path!!, listCameraFolders())
            else -> DirectoryListing(path!!, listFolder(segments.last()))
        }
    }

    override suspend fun listCameraFolders(): List<RemoteEntry> = withContext(Dispatchers.IO) {
        val page = fetchPage(baseUrl.newBuilder().encodedPath("/photo").build())
        return@withContext page.folders.map { dir("DCIM/$it") }
    }

    private suspend fun listFolder(folder: String): List<RemoteEntry> {
        val result = LinkedHashMap<String, RemoteEntry>()
        // ftype=0: photos (JPEG + RAW), ftype=1: videos. Parameters mirror the card's own links.
        for (ftype in listOf("0", "1")) {
            val first = baseUrl.newBuilder().encodedPath("/photo")
                .addQueryParameter("vtype", "0")
                .addQueryParameter("fdir", folder)
                .addQueryParameter("ftype", ftype)
                .addQueryParameter("devw", "320")
                .addQueryParameter("devh", "356")
                .addQueryParameter("folderFlag", "0")
                .build()
            val visited = mutableSetOf<String>()
            val queue = ArrayDeque(listOf(first))
            while (queue.isNotEmpty() && visited.size < MAX_PAGES) {
                val url = queue.removeFirst()
                if (!visited.add(url.toString())) continue
                val page = fetchPage(url)
                page.files.forEach { result.putIfAbsent(it.path.uppercase(), it) }
                page.pageLinks.filter { it.toString() !in visited }.forEach(queue::addLast)
            }
            if (visited.size > 1) capabilities = capabilities.copy(pagination = true)
        }
        return result.values.toList()
    }

    override fun thumbnailUrl(file: RemoteEntry): String? = file.thumbnailUrl

    override suspend fun download(file: RemoteEntry, rangeStart: Long, rangeEnd: Long?): Response = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(file.url).get()
        if (rangeStart > 0 || rangeEnd != null) builder.header("Range", "bytes=$rangeStart-${rangeEnd ?: ""}")
        // See EzShareDirectoryClient.download: a bounded read is followed by a fresh connection.
        if (rangeEnd != null) builder.header("Connection", "close")
        val response = http.newCall(builder.build()).await()
        if (!response.isSuccessful) {
            response.close()
            throw CardHttpException(response.code, file.url)
        }
        return@withContext response
    }

    override fun close() = Unit

    private suspend fun fetchPage(url: HttpUrl): EzSharePhotoParser.Page {
        val response = http.newCall(Request.Builder().url(url).get().build()).await()
        if (!response.isSuccessful) {
            response.close()
            throw CardHttpException(response.code, url.toString())
        }
        return EzSharePhotoParser.parse(response.readPage(), url)
    }

    private fun dir(path: String) = RemoteEntry(
        path = path, name = path.substringAfterLast('/'), isDirectory = true, url = baseUrl.toString(),
    )

    private companion object {
        const val MAX_PAGES = 200
    }
}
