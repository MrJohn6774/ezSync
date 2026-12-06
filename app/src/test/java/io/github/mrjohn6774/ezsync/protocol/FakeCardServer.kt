package io.github.mrjohn6774.ezsync.protocol

import io.github.mrjohn6774.ezsync.Fixtures
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer

/**
 * Serves the hardware-captured LZ1801 pages from MockWebServer. Absolute links in the captures
 * point at 192.168.4.1; [rewriteHost] rewrites them to the mock server so they stay "card" links.
 */
class FakeCardServer(private val files: MutableMap<String, ByteArray> = mutableMapOf()) : Dispatcher() {
    val server = MockWebServer()
    var listingOverride: ((String) -> MockResponse?)? = null
    val requests = mutableListOf<String>()

    /** Range header of each /download request (null when absent), in order. */
    val downloadRanges = mutableListOf<String?>()

    fun start(): FakeCardServer { server.dispatcher = this; server.start(); return this }
    fun shutdown() = server.close()

    fun putFile(dosPath: String, bytes: ByteArray) { files[dosPath.uppercase()] = bytes }

    private fun page(name: String) = MockResponse.Builder()
        .code(200).addHeader("Content-Type", "text/html;")
        .body(Fixtures.text("${Fixtures.HW}/$name").replace("192.168.4.1", "${server.hostName}:${server.port}"))
        .build()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val url = request.url
        requests += url.encodedPath + "?" + (url.encodedQuery ?: "")
        listingOverride?.invoke(url.toString())?.let { return it }
        return when (url.encodedPath) {
            "/" -> page("root.html")
            "/client" -> page("client-version.xml")
            "/photo" -> page("photo-default.html")
            "/dir" -> when (url.encodedQuery) {
                "dir=A:" -> page("dir-root.html")
                "dir=A:%5CDCIM" -> page("dir-dcim.html")
                "dir=A:%5CDCIM%5C102ND810" -> page("dir-102nd810.html")
                "dir=A:%5CDCIM%5C100DSCIM" -> page("dir-100dscim.html")
                else -> MockResponse.Builder().code(404).body("not found").build()
            }
            "/download" -> {
                val key = url.queryParameter("file")?.uppercase()
                val bytes = files[key]
                if (bytes == null) page("download-404.html").newBuilder().code(404).build()
                else {
                    val range = request.headers["Range"]
                    downloadRanges += range
                    if (range != null) {
                        val spec = range.removePrefix("bytes=")
                        val start = spec.substringBefore('-').toInt()
                        val end = spec.substringAfter('-').toIntOrNull()?.coerceAtMost(bytes.size - 1) ?: (bytes.size - 1)
                        MockResponse.Builder().code(206)
                            .addHeader("Content-Range", "bytes $start-$end/${bytes.size}")
                            .addHeader("Content-Type", "image/jpeg")
                            .body(Buffer().write(bytes, start, end + 1 - start)).build()
                    } else {
                        MockResponse.Builder().code(200).addHeader("Content-Type", "image/jpeg")
                            .body(Buffer().write(bytes)).build()
                    }
                }
            }
            "/thumbnail" -> MockResponse.Builder().code(200).addHeader("Content-Type", "image/jpeg")
                .body(Buffer().write(Fixtures.bytes("${Fixtures.HW}/thumbnail-jpg.jpg"))).build()
            else -> MockResponse.Builder().code(404).build()
        }
    }
}
