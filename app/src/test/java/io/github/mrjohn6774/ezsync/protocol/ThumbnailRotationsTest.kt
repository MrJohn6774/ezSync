package io.github.mrjohn6774.ezsync.protocol

import io.github.mrjohn6774.ezsync.SyntheticJpeg
import io.github.mrjohn6774.ezsync.core.network.CardHttpClientFactory
import io.github.mrjohn6774.ezsync.core.protocol.ThumbnailRotations
import io.github.mrjohn6774.ezsync.core.protocol.ezshare.EzShareDirectoryClient
import io.github.mrjohn6774.ezsync.core.protocol.mock.MockCardClient
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class ThumbnailRotationsTest {
    private lateinit var card: FakeCardServer

    @get:Rule val tmp = TemporaryFolder()

    @Before fun setUp() { card = FakeCardServer().start() }
    @After fun tearDown() = card.shutdown()

    @Test fun `reads only the start of the file and caches the result`() = runTest {
        card.putFile("DCIM\\102ND810\\_CYH5714.JPG", SyntheticJpeg.file(orientation = 6, size = 100_000))
        val base = card.server.url("/")
        val client = EzShareDirectoryClient(CardHttpClientFactory.create(base, null), base)
        val entry = client.listDirectory("DCIM/102ND810").entries.first { it.name == "_CYH5714.JPG" }
        val rotations = ThumbnailRotations { client }

        assertNull(rotations.known(entry))
        assertEquals(90, rotations.load(entry))
        assertEquals(listOf<String?>("bytes=0-8191"), card.downloadRanges)
        assertEquals(90, rotations.known(entry))
        assertEquals(90, rotations.load(entry))
        assertEquals(1, card.downloadRanges.size) // second call served from the cache
    }

    @Test fun `a card that ignores Range still works`() = runTest {
        val mock = MockCardClient().apply { put("DCIM/100/A.JPG", SyntheticJpeg.file(orientation = 8, size = 50_000)) }
        val entry = mock.listDirectory("DCIM/100").entries.single()
        assertEquals(270, ThumbnailRotations { mock }.load(entry))
    }

    @Test fun `no orientation and HTTP errors mean unrotated and are remembered`() = runTest {
        val mock = MockCardClient().apply { put("DCIM/100/A.JPG", SyntheticJpeg.file(orientation = null, size = 1000)) }
        val entry = mock.listDirectory("DCIM/100").entries.single()
        val rotations = ThumbnailRotations { mock }
        assertEquals(0, rotations.load(entry))
        assertEquals(0, rotations.known(entry))

        val gone = entry.copy(path = "DCIM/100/GONE.JPG", url = "http://mock.card/download?file=DCIM/100/GONE.JPG")
        assertEquals(0, rotations.load(gone)) // 404
        assertEquals(0, rotations.known(gone))
    }

    @Test fun `link failures are not remembered`() = runTest {
        val mock = MockCardClient().apply { put("DCIM/100/A.JPG", SyntheticJpeg.file(orientation = 3, size = 1000)) }
        val entry = mock.listDirectory("DCIM/100").entries.single()
        val rotations = ThumbnailRotations { mock }
        mock.failure = IOException("camera asleep")
        assertEquals(0, rotations.load(entry))
        assertNull(rotations.known(entry))
        mock.failure = null
        assertEquals(180, rotations.load(entry))
    }

    @Test fun `no card means unrotated, not remembered`() = runTest {
        val mock = MockCardClient().apply { put("DCIM/100/A.JPG", SyntheticJpeg.file(orientation = 6, size = 1000)) }
        val entry = mock.listDirectory("DCIM/100").entries.single()
        val rotations = ThumbnailRotations { null }
        assertEquals(0, rotations.load(entry))
        assertNull(rotations.known(entry))
    }

    @Test fun `rotations survive a restart through the file store and are not read again`() = runTest {
        val mock = MockCardClient().apply {
            put("DCIM/100/A.JPG", SyntheticJpeg.file(orientation = 6, size = 1000))
            put("DCIM/100/B.JPG", SyntheticJpeg.file(orientation = 1, size = 1000))
        }
        val (a, b) = mock.listDirectory("DCIM/100").entries
        val file = tmp.root.resolve("cache/rotations.txt")
        val first = ThumbnailRotations(ThumbnailRotations.FileStore(file)) { mock }
        assertEquals(90, first.load(a))
        assertEquals(0, first.load(b))

        mock.failure = IOException("card gone") // a second session must not need the card
        val second = ThumbnailRotations(ThumbnailRotations.FileStore(file)) { mock }
        assertNull(second.known(a)) // nothing until restored
        second.restore()
        assertEquals(90, second.known(a))
        assertEquals(0, second.load(b))
    }

    @Test fun `file store skips junk lines and starts over when too large`() {
        val file = tmp.root.resolve("rotations.txt")
        file.writeText("k1\t90\nbroken line\nk2\t45\n\tk3\nk4\t270\n")
        assertEquals(mapOf("k1" to 90, "k4" to 270), ThumbnailRotations.FileStore(file).loadAll())

        val store = ThumbnailRotations.FileStore(file, maxBytes = 10)
        assertEquals(emptyMap<String, Int>(), store.loadAll())
        store.save("bad\nkey", 90)
        store.save("k5", 180)
        assertEquals(mapOf("k5" to 180), ThumbnailRotations.FileStore(file).loadAll())
    }
}
