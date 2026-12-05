package io.github.mrjohn6774.ezsync.sync

import io.github.mrjohn6774.ezsync.Fixtures
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.network.CardHttpClientFactory
import io.github.mrjohn6774.ezsync.core.protocol.ezshare.EzShareDirectoryClient
import io.github.mrjohn6774.ezsync.core.protocol.mock.MockCardClient
import io.github.mrjohn6774.ezsync.core.sync.CardDownloader
import io.github.mrjohn6774.ezsync.core.sync.VerificationException
import io.github.mrjohn6774.ezsync.protocol.FakeCardServer
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest

class CardDownloaderTest {
    /** Minimal structurally valid JPEG: SOI, a COM segment of filler, EOI. */
    private fun jpeg(size: Int): ByteArray {
        val b = ByteArray(size)
        b[0] = 0xFF.toByte(); b[1] = 0xD8.toByte(); b[2] = 0xFF.toByte(); b[3] = 0xFE.toByte()
        for (i in 4 until size - 2) b[i] = (i % 200).toByte()
        b[size - 2] = 0xFF.toByte(); b[size - 1] = 0xD9.toByte()
        return b
    }

    private fun entry(name: String, size: Long?, exact: Boolean = true) = RemoteEntry(
        path = "DCIM/100/$name", name = name, isDirectory = false, url = "http://mock.card/$name",
        sizeBytes = size, sizeExact = exact,
    )

    private suspend fun run(client: MockCardClient, e: RemoteEntry): Pair<ByteArray, String> {
        val out = ByteArrayOutputStream()
        val r = CardDownloader.download(client, e, out)
        return out.toByteArray() to r.sha256
    }

    @Test fun `streams bytes unchanged and hashes them`() = runTest {
        val data = jpeg(300_000)
        val card = MockCardClient().apply { put("DCIM/100/A.JPG", data) }
        val (bytes, sha) = run(card, entry("A.JPG", data.size.toLong()))
        assertArrayEquals(data, bytes)
        val expected = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        assertEquals(expected, sha)
    }

    @Test fun `truncated jpeg is rejected`() = runTest {
        val data = jpeg(10_000).copyOf(9_000)
        val card = MockCardClient().apply { put("DCIM/100/A.JPG", data) }
        try { run(card, entry("A.JPG", null)); fail() } catch (e: VerificationException) {
            assertTrue(e.message!!.contains("truncated"))
        }
    }

    @Test fun `size mismatch with listing is rejected but KB rounding tolerated`() = runTest {
        val data = jpeg(10_240)
        val card = MockCardClient().apply { put("DCIM/100/A.JPG", data) }
        run(card, entry("A.JPG", 10L * 1024 + 500, exact = false)) // within 1 KB
        try { run(card, entry("A.JPG", 20L * 1024, exact = false)); fail() } catch (_: VerificationException) {}
    }

    @Test fun `html error page instead of image is rejected`() = runTest {
        val card = MockCardClient().apply { put("DCIM/100/A.JPG", Fixtures.bytes("${Fixtures.HW}/download-404.html")) }
        try { run(card, entry("A.JPG", null)); fail() } catch (e: VerificationException) {
            assertTrue(e.message!!.contains("HTML"))
        }
    }

    @Test fun `trailing padding after EOI is accepted`() = runTest {
        val data = jpeg(5000) + ByteArray(64)
        val card = MockCardClient().apply { put("DCIM/100/A.JPG", data) }
        run(card, entry("A.JPG", data.size.toLong()))
    }

    @Test fun `NEF files skip JPEG structure checks`() = runTest {
        val data = ByteArray(4096) { 0x4D }
        val card = MockCardClient().apply { put("DCIM/100/A.NEF", data) }
        run(card, entry("A.NEF", 4096))
    }

    @Test fun `real EXIF thumbnail fixture passes jpeg checks`() = runTest {
        val data = Fixtures.bytes("${Fixtures.HW}/thumbnail-jpg.jpg")
        val card = MockCardClient().apply { put("DCIM/100/T.JPG", data) }
        run(card, entry("T.JPG", data.size.toLong()))
    }

    @Test fun `incorrect content length is detected`() = runTest {
        val card = FakeCardServer().start()
        try {
            val body = jpeg(20_000)
            card.listingOverride = { url ->
                if ("/download" in url) MockResponse.Builder().code(200)
                    .addHeader("Content-Length", "30000")
                    .body(Buffer().write(body))
                    .onResponseBody(SocketEffect.ShutdownConnection)
                    .build() else null
            }
            val base = card.server.url("/")
            val client = EzShareDirectoryClient(CardHttpClientFactory.create(base, null), base)
            try {
                CardDownloader.download(client, entry("A.JPG", null).copy(url = base.resolve("download?file=A.JPG").toString()), ByteArrayOutputStream())
                fail()
            } catch (e: IOException) { /* incomplete body surfaces as IOException or VerificationException */ }
        } finally { card.shutdown() }
    }

    @Test fun `connection drop mid-transfer surfaces as IOException`() = runTest {
        val card = FakeCardServer().start()
        try {
            card.listingOverride = { url ->
                if ("/download" in url) MockResponse.Builder().code(200)
                    .body(Buffer().write(jpeg(500_000)))
                    .onResponseBody(SocketEffect.ShutdownConnection)
                    .build() else null
            }
            val base = card.server.url("/")
            val client = EzShareDirectoryClient(CardHttpClientFactory.create(base, null), base)
            try {
                CardDownloader.download(client, entry("A.JPG", null).copy(url = base.resolve("download?file=A.JPG").toString()), ByteArrayOutputStream())
                fail()
            } catch (e: IOException) { /* expected */ }
        } finally { card.shutdown() }
    }
}
