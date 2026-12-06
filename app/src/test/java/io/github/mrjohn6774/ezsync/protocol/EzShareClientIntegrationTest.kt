package io.github.mrjohn6774.ezsync.protocol

import io.github.mrjohn6774.ezsync.core.model.ProtocolType
import io.github.mrjohn6774.ezsync.core.network.CardHttpClientFactory
import io.github.mrjohn6774.ezsync.core.protocol.CardHttpException
import io.github.mrjohn6774.ezsync.core.protocol.DestinationRejectedException
import io.github.mrjohn6774.ezsync.core.protocol.DetectionResult
import io.github.mrjohn6774.ezsync.core.protocol.ProtocolDetector
import io.github.mrjohn6774.ezsync.core.protocol.ezshare.EzShareDirectoryClient
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException

class EzShareClientIntegrationTest {
    private lateinit var card: FakeCardServer

    @Before fun setUp() { card = FakeCardServer().start() }
    @After fun tearDown() = card.shutdown()

    private fun base() = card.server.url("/")
    private fun http() = CardHttpClientFactory.create(base(), null)

    @Test fun `detection selects the directory adapter and detects thumbnails`() = runTest {
        val r = ProtocolDetector(http(), base()).detect()
        r as DetectionResult.Supported
        assertEquals(ProtocolType.EZSHARE_DIRECTORY, r.probe.protocol)
        assertTrue(r.probe.capabilities.thumbnails)
        assertTrue(r.probe.firmwareVersion!!.startsWith("LZ1801EDPG"))
    }

    @Test fun `detection falls back to photo adapter when dir is missing`() = runTest {
        card.listingOverride = { url -> if ("/dir" in url) MockResponse.Builder().code(404).build() else null }
        val r = ProtocolDetector(http(), base()).detect()
        r as DetectionResult.Supported
        assertEquals(ProtocolType.EZSHARE_PHOTO, r.probe.protocol)
    }

    @Test fun `HTTP 200 with unrelated content is unsupported firmware`() = runTest {
        card.listingOverride = { MockResponse.Builder().code(200).body("<html><body>Hello router</body></html>").build() }
        val r = ProtocolDetector(http(), base()).detect()
        assertTrue(r is DetectionResult.Unsupported)
        assertEquals(2, (r as DetectionResult.Unsupported).attempts.size)
    }

    @Test fun `listMedia walks DCIM folders and returns files only`() = runTest {
        val client = EzShareDirectoryClient(http(), base())
        val media = client.listMedia()
        assertEquals(11, media.size) // 6 in 102ND810 + 5 in 100DSCIM
        assertTrue(media.none { it.isDirectory })
        assertTrue(card.requests.none { it.contains("FSEVEN") || it.contains("MISC") })
    }

    @Test fun `download follows the card URL and supports range`() = runTest {
        val bytes = ByteArray(1000) { it.toByte() }
        card.putFile("DCIM\\102ND810\\_CYH5714.JPG", bytes)
        val client = EzShareDirectoryClient(http(), base())
        val entry = client.listDirectory("DCIM/102ND810").entries.first { it.name == "_CYH5714.JPG" }
        client.download(entry).use { assertEquals(1000, it.body.bytes().size) }
        client.download(entry, rangeStart = 600).use {
            assertEquals(206, it.code)
            assertEquals(400, it.body.bytes().size)
        }
    }

    @Test fun `missing file is a 404 error not a successful download`() = runTest {
        val client = EzShareDirectoryClient(http(), base())
        val entry = client.listDirectory("DCIM/102ND810").entries.first()
        try { client.download(entry); fail() } catch (e: CardHttpException) { assertEquals(404, e.code) }
    }

    @Test fun `failed listing is an error not an empty card`() = runTest {
        card.listingOverride = { url -> if ("102ND810" in url) MockResponse.Builder().code(503).build() else null }
        val client = EzShareDirectoryClient(http(), base())
        try { client.listMedia(); fail() } catch (e: CardHttpException) { assertEquals(503, e.code) }
    }

    @Test fun `requests to other hosts are rejected before connecting`() {
        val client = http()
        try {
            client.newCall(Request.Builder().url("http://example.com/").build()).execute()
            fail()
        } catch (e: DestinationRejectedException) { /* expected */ }
    }

    @Test fun `redirects are not followed`() {
        card.listingOverride = { MockResponse.Builder().code(302).addHeader("Location", "http://example.com/").build() }
        http().newCall(Request.Builder().url(base()).build()).execute().use { assertEquals(302, it.code) }
    }

    @Test fun `thumbnail url uses file and folder names`() = runTest {
        val client = EzShareDirectoryClient(http(), base())
        client.probe()
        val entry = client.listDirectory("DCIM/102ND810").entries.first { it.name == "_CYH5714.JPG" }
        val url = client.thumbnailUrl(entry)!!
        assertTrue(url.endsWith("/thumbnail?fname=_CYH5714.JPG&fdir=102ND810&ftype=0"))
    }

    private fun emptyGallery() = MockResponse.Builder().code(200).addHeader("Content-Type", "text/html;")
        .body("<html><body>No photos</body></html>").build()

    @Test fun `an empty card's gallery leaves thumbnails undecided until photos appear`() = runTest {
        var cardEmpty = true
        card.listingOverride = { url ->
            when {
                "/photo" in url && cardEmpty -> emptyGallery()
                else -> null
            }
        }
        val client = EzShareDirectoryClient(http(), base())
        val probe = client.probe()
        assertFalse(probe.capabilities.thumbnails)
        assertTrue(probe.notes.any { "unknown" in it })

        client.listDirectory(null) // root has no photos: no need to look again
        assertEquals(1, card.requests.count { it.startsWith("/photo") })

        cardEmpty = false // the user takes a shot; the gallery now links thumbnails
        val entry = client.listDirectory("DCIM/102ND810").entries.first { it.name == "_CYH5714.JPG" }
        assertTrue(client.getCapabilities().thumbnails)
        assertTrue(client.thumbnailUrl(entry)!!.contains("/thumbnail?"))

        client.listDirectory("DCIM/102ND810") // decided: no more gallery requests
        assertEquals(2, card.requests.count { it.startsWith("/photo") })
    }

    @Test fun `a gallery without thumbnail links once there are photos means no thumbnails`() = runTest {
        card.listingOverride = { url -> if ("/photo" in url) emptyGallery() else null }
        val client = EzShareDirectoryClient(http(), base())
        client.probe()
        val entry = client.listDirectory("DCIM/102ND810").entries.first { it.name == "_CYH5714.JPG" }
        assertFalse(client.getCapabilities().thumbnails)
        assertEquals(null, client.thumbnailUrl(entry))
        client.listDirectory("DCIM/102ND810")
        assertEquals(2, card.requests.count { it.startsWith("/photo") })
    }

    @Test fun `no gallery page means no thumbnails, decided at once`() = runTest {
        card.listingOverride = { url -> if ("/photo" in url) MockResponse.Builder().code(404).build() else null }
        val client = EzShareDirectoryClient(http(), base())
        assertFalse(client.probe().capabilities.thumbnails)
        client.listDirectory("DCIM/102ND810")
        assertEquals(1, card.requests.count { it.startsWith("/photo") })
    }

    @Test fun `unreachable server raises IOException from detection`() = runTest {
        val dead = base()
        card.shutdown()
        try { ProtocolDetector(http(), dead).detect(); fail() } catch (e: IOException) { assertFalse(e is DestinationRejectedException) }
    }
}
