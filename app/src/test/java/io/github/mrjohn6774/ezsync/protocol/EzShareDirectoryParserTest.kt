package io.github.mrjohn6774.ezsync.protocol

import io.github.mrjohn6774.ezsync.Fixtures
import io.github.mrjohn6774.ezsync.core.model.FileKind
import io.github.mrjohn6774.ezsync.core.protocol.UnrecognizedResponseException
import io.github.mrjohn6774.ezsync.core.protocol.ezshare.EzShareDirectoryParser
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class EzShareDirectoryParserTest {
    private val utc = ZoneOffset.UTC
    private fun url(q: String) = "http://192.168.4.1/dir?dir=$q".toHttpUrl()

    @Test fun `root listing distinguishes directories and files and keeps short-name links`() {
        val listing = EzShareDirectoryParser.parse(Fixtures.text("${Fixtures.HW}/dir-root.html"), url("A:"), "", utc)
        val dirs = listing.entries.filter { it.isDirectory }
        val files = listing.entries.filterNot { it.isDirectory }
        assertEquals(listOf("DCIM", "MISC", "FSEVEN~1", "LOST.DIR", "SYSTEM~1"), dirs.map { it.path })
        // Display name differs from the 8.3 link name.
        assertEquals(".fseventsd", dirs[2].name)
        assertEquals("System Volume Information", dirs[4].name)
        assertEquals(listOf("NIKON001.DSC", "EZSHARE.CFG"), files.map { it.path })
        assertEquals("ezshare.cfg", files[1].name)
        assertTrue(listing.parseWarnings.isEmpty())
    }

    @Test fun `camera folder listing parses sizes timestamps and download urls`() {
        val listing = EzShareDirectoryParser.parse(
            Fixtures.text("${Fixtures.HW}/dir-102nd810.html"), url("A:%5CDCIM%5C102ND810"), "DCIM/102ND810", utc,
        )
        assertEquals(6, listing.entries.size) // "." and ".." skipped
        val jpg = listing.entries.first { it.name == "_CYH5714.JPG" }
        assertEquals("DCIM/102ND810/_CYH5714.JPG", jpg.path)
        assertEquals(17843L * 1024, jpg.sizeBytes)
        assertFalse(jpg.sizeExact)
        assertEquals(LocalDateTime.of(2026, 12, 6, 5, 37, 22).toInstant(utc).toEpochMilli(), jpg.modifiedAt)
        assertEquals("http://192.168.4.1/download?file=DCIM%5C102ND810%5C_CYH5714.JPG", jpg.url)
        assertEquals(FileKind.JPEG, jpg.kind)
        assertEquals(4, listing.entries.count { it.kind == FileKind.RAW })
        assertTrue(listing.parseWarnings.isEmpty())
    }

    @Test fun `space padded single digit time fields parse`() {
        val listing = EzShareDirectoryParser.parse(
            Fixtures.text("${Fixtures.HW}/dir-102nd810.html"), url("A:%5CDCIM%5C102ND810"), "DCIM/102ND810", utc,
        )
        val nef = listing.entries.first { it.name == "_CYH5712.NEF" } // "4:17: 4"
        assertEquals(LocalDateTime.of(2026, 12, 6, 4, 17, 4).toInstant(utc).toEpochMilli(), nef.modifiedAt)
    }

    @Test fun `dcim listing skips self and parent links`() {
        val listing = EzShareDirectoryParser.parse(Fixtures.text("${Fixtures.HW}/dir-dcim.html"), url("A:%5CDCIM"), "DCIM", utc)
        assertEquals(listOf("DCIM/100DSCIM", "DCIM/102ND810"), listing.entries.map { it.path })
        assertTrue(listing.entries.all { it.isDirectory })
    }

    @Test fun `video folder entries are classified as video`() {
        val listing = EzShareDirectoryParser.parse(
            Fixtures.text("${Fixtures.HW}/dir-100dscim.html"), url("A:%5CDCIM%5C100DSCIM"), "DCIM/100DSCIM", utc,
        )
        assertEquals(5, listing.entries.size)
        assertTrue(listing.entries.all { it.kind == FileKind.VIDEO })
    }

    @Test fun `malformed rows are reported not fatal`() {
        val listing = EzShareDirectoryParser.parse(
            Fixtures.text("${Fixtures.SYN}/dir-malformed.html"), url("A:%5CDCIM%5C101ND810"), "DCIM/101ND810", utc,
        )
        val names = listing.entries.map { it.name }
        assertTrue("DSC_0001.JPG" in names)
        assertFalse("BROKEN.JPG" in names)
        assertTrue(listing.parseWarnings.any { "BROKEN.JPG" in it })
        // Unclosed <a> on the long-name row must not swallow the following row.
        val long = listing.entries.first { it.name == "My Shot (final).jpg" }
        assertEquals("DCIM/101ND810/MY SHOT ~1.JPG", long.path)
        val third = listing.entries.first { it.name == "DSC_0003.JPG" }
        assertEquals(5L * 1024, third.sizeBytes)
        // Relative download link resolved against the page URL.
        assertEquals("http://192.168.4.1/download?file=DCIM%5C101ND810%5CDSC_0003.JPG", third.url)
    }

    @Test(expected = UnrecognizedResponseException::class)
    fun `welcome page is not accepted as a listing`() {
        EzShareDirectoryParser.parse(Fixtures.text("${Fixtures.HW}/publicdir-welcome.html"), url("A:"), "", utc)
    }

    @Test fun `404 page and photo page are not listings`() {
        assertFalse(EzShareDirectoryParser.looksLikeListing(Fixtures.text("${Fixtures.HW}/download-404.html")))
        assertFalse(EzShareDirectoryParser.looksLikeListing(Fixtures.text("${Fixtures.HW}/photo-default.html")))
        assertFalse(EzShareDirectoryParser.looksLikeListing(Fixtures.text("${Fixtures.HW}/root.html")))
        assertFalse(EzShareDirectoryParser.looksLikeListing(""))
    }

    @Test fun `invalid dates yield null timestamp`() {
        val html = """<html><head><title>Index of A:</title></head><body><pre>
   2026-13-40   25:61:99           1KB  <a href="download?file=X.JPG"> X.JPG</a>
</pre></body></html>"""
        val e = EzShareDirectoryParser.parse(html, url("A:"), "", utc).entries.single()
        assertNull(e.modifiedAt)
    }
}
