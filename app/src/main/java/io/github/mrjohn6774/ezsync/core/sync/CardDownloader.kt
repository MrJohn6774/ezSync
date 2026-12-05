package io.github.mrjohn6774.ezsync.core.sync

import io.github.mrjohn6774.ezsync.core.model.FileKind
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.protocol.CardClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import kotlin.math.abs

/** Download finished but the bytes failed a check. Retrying may help (file still being written). */
class VerificationException(message: String) : IOException(message)

data class DownloadResult(val bytes: Long, val sha256: String, val contentLength: Long?)

/**
 * Streams a remote file into [OutputStream] while hashing it, then verifies it (spec 7.4):
 * HTTP status (via the client), Content-Length, listed size, HTML-instead-of-image, JPEG SOI/EOI.
 * Never buffers the whole file in memory.
 */
object CardDownloader {
    private const val CHUNK = 64 * 1024

    suspend fun download(
        client: CardClient,
        entry: RemoteEntry,
        sink: OutputStream,
        onProgress: (bytes: Long, total: Long?) -> Unit = { _, _ -> },
    ): DownloadResult = withContext(Dispatchers.IO) {
        val response = client.download(entry)
        // Cancelling the coroutine aborts a blocking read by cancelling the HTTP call.
        val cancelHook = coroutineContext.job.invokeOnCompletion { response.close() }
        try {
            response.use { r ->
                val contentType = r.header("Content-Type").orEmpty()
                val contentLength = r.body.contentLength().takeIf { it >= 0 }
                val digest = MessageDigest.getInstance("SHA-256")
                val inspector = ContentInspector()
                val buffer = ByteArray(CHUNK)
                var total = 0L
                r.body.byteStream().use { input ->
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (total == 0L) inspector.checkStart(buffer, n, contentType)
                        inspector.trackTail(buffer, n)
                        digest.update(buffer, 0, n)
                        sink.write(buffer, 0, n)
                        total += n
                        onProgress(total, contentLength)
                    }
                }
                sink.flush()
                verify(entry, total, contentLength, inspector)
                DownloadResult(total, digest.digest().toHex(), contentLength)
            }
        } finally {
            cancelHook.dispose()
        }
    }

    internal fun verify(entry: RemoteEntry, total: Long, contentLength: Long?, inspector: ContentInspector) {
        if (total == 0L) throw VerificationException("Empty download")
        if (contentLength != null && contentLength != total) {
            throw VerificationException("Incomplete: received $total of $contentLength bytes")
        }
        entry.sizeBytes?.let { listed ->
            val tolerance = if (entry.sizeExact) 0L else 1024L
            if (abs(listed - total) > tolerance) {
                throw VerificationException("Size $total does not match listed size $listed")
            }
        }
        if (entry.kind == FileKind.JPEG) {
            if (!inspector.startsWithSoi) throw VerificationException("Not a JPEG (missing SOI marker)")
            if (!inspector.endsWithEoi()) throw VerificationException("JPEG is truncated (missing EOI marker)")
        }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}

/** Looks at the first and last bytes of a stream without keeping it in memory. */
class ContentInspector {
    var startsWithSoi = false
        private set
    private val tail = ByteArray(TAIL)
    private var tailLen = 0

    fun checkStart(buf: ByteArray, n: Int, contentType: String) {
        val firstNonSpace = (0 until n).firstOrNull { !buf[it].toInt().toChar().isWhitespace() }
        val looksHtml = firstNonSpace != null && buf[firstNonSpace] == '<'.code.toByte()
        if (contentType.startsWith("text/html", ignoreCase = true) || looksHtml) {
            throw VerificationException("Card returned an HTML page instead of the file")
        }
        startsWithSoi = n >= 3 && buf[0] == 0xFF.toByte() && buf[1] == 0xD8.toByte() && buf[2] == 0xFF.toByte()
    }

    fun trackTail(buf: ByteArray, n: Int) {
        if (n >= TAIL) {
            System.arraycopy(buf, n - TAIL, tail, 0, TAIL)
            tailLen = TAIL
        } else {
            val keep = minOf(tailLen, TAIL - n)
            System.arraycopy(tail, tailLen - keep, tail, 0, keep)
            System.arraycopy(buf, 0, tail, keep, n)
            tailLen = keep + n
        }
    }

    /** EOI (FF D9) within the last bytes; some cameras pad after it. */
    fun endsWithEoi(): Boolean {
        for (i in tailLen - 2 downTo 0) {
            if (tail[i] == 0xFF.toByte() && tail[i + 1] == 0xD9.toByte()) {
                // Everything after EOI must be padding (0x00 or 0xFF).
                return (i + 2 until tailLen).all { tail[it] == 0.toByte() || tail[it] == 0xFF.toByte() }
            }
        }
        return false
    }

    private companion object { const val TAIL = 4096 }
}
