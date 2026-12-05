package io.github.mrjohn6774.ezsync.core.network

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import java.nio.charset.Charset
import kotlin.coroutines.resumeWithException

/** Executes the call asynchronously; cancelling the coroutine cancels the HTTP call. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, value, _ -> value.close() }
        }
    })
}

/** Max bytes read from an HTML page; card pages are small, this bounds malicious/broken responses. */
const val MAX_PAGE_BYTES = 4L * 1024 * 1024

/**
 * Reads a text body. ez Share pages declare gb2312 but contain only ASCII and UTF-8 file names;
 * decoding as UTF-8 keeps both intact.
 */
suspend fun Response.readPage(charset: Charset = Charsets.UTF_8): String = withContext(Dispatchers.IO) { use { r ->
    val source = r.body.source()
    // request() buffers until N bytes or EOF; true means the page is larger than allowed.
    if (source.request(MAX_PAGE_BYTES + 1)) {
        throw IOException("Card page exceeds ${MAX_PAGE_BYTES / 1024} KiB")
    }
    String(source.buffer.readByteArray(), charset)
} }
