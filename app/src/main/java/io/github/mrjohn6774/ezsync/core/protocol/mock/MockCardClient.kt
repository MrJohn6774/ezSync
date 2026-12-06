package io.github.mrjohn6774.ezsync.core.protocol.mock

import io.github.mrjohn6774.ezsync.core.model.CardCapabilities
import io.github.mrjohn6774.ezsync.core.model.DirectoryListing
import io.github.mrjohn6774.ezsync.core.model.ProtocolType
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.protocol.CardClient
import io.github.mrjohn6774.ezsync.core.protocol.CardHttpException
import io.github.mrjohn6774.ezsync.core.protocol.ProbeResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory card for tests and offline UI work. Not a firmware emulation: it does not parse HTML.
 * Files can be added while "connected" to simulate new captures.
 */
class MockCardClient : CardClient {
    override val protocol = ProtocolType.MOCK

    private val files = ConcurrentHashMap<String, Pair<RemoteEntry, ByteArray>>()

    /** When non-null, every call fails with this exception (simulates the camera going to sleep). */
    @Volatile var failure: IOException? = null

    fun put(path: String, bytes: ByteArray, modifiedAt: Long = System.currentTimeMillis()) {
        val name = path.substringAfterLast('/')
        files[path.uppercase()] = RemoteEntry(
            path = path, name = name, isDirectory = false, url = "http://mock.card/download?file=$path",
            sizeBytes = bytes.size.toLong(), sizeExact = true, modifiedAt = modifiedAt,
        ) to bytes
    }

    fun remove(path: String) { files.remove(path.uppercase()) }

    override suspend fun probe(): ProbeResult { check(); return ProbeResult(protocol, getCapabilities(), "mock") }

    override fun getCapabilities() = CardCapabilities(
        directoryBrowsing = true, rawDiscovery = true, rawDownload = true, videoDownload = true,
        exactFileSize = true, remoteTimestamps = true,
    )

    override suspend fun listDirectory(path: String?): DirectoryListing {
        check()
        val prefix = path.orEmpty().trim('/')
        val depth = if (prefix.isEmpty()) 0 else prefix.count { it == '/' } + 1
        val children = LinkedHashMap<String, RemoteEntry>()
        for ((entry, _) in files.values) {
            if (prefix.isNotEmpty() && !entry.path.uppercase().startsWith(prefix.uppercase() + "/")) continue
            val parts = entry.path.split('/')
            if (parts.size == depth + 1) {
                children[entry.path.uppercase()] = entry
            } else {
                val dirPath = parts.take(depth + 1).joinToString("/")
                children.putIfAbsent(dirPath.uppercase(), RemoteEntry(dirPath, parts[depth], true, "http://mock.card/dir?dir=$dirPath"))
            }
        }
        return DirectoryListing(prefix, children.values.sortedBy { it.path })
    }

    override suspend fun listCameraFolders(): List<RemoteEntry> = listDirectory("DCIM").entries.filter { it.isDirectory }

    override fun thumbnailUrl(file: RemoteEntry): String? = null

    override suspend fun download(file: RemoteEntry, rangeStart: Long, rangeEnd: Long?): Response {
        check()
        val (_, bytes) = files[file.path.uppercase()] ?: throw CardHttpException(404, file.url)
        return Response.Builder()
            .request(Request.Builder().url(file.url).build())
            .protocol(Protocol.HTTP_1_1)
            .code(200).message("OK")
            .header("Content-Length", bytes.size.toString())
            .body(bytes.toResponseBody("image/jpeg".toMediaType()))
            .build()
    }

    override fun close() = Unit

    private fun check() { failure?.let { throw it } }
}
