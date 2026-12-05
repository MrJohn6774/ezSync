package io.github.mrjohn6774.ezsync.protocol

import io.github.mrjohn6774.ezsync.Fixtures
import io.github.mrjohn6774.ezsync.core.protocol.UnrecognizedResponseException
import io.github.mrjohn6774.ezsync.core.protocol.ezshare.EzSharePhotoParser
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class EzSharePhotoParserTest {
    private val utc = ZoneOffset.UTC
    private val pageUrl = "http://192.168.4.1/photo".toHttpUrl()

    @Test fun `gallery page yields folders files and thumbnails`() {
        val page = EzSharePhotoParser.parse(Fixtures.text("${Fixtures.HW}/photo-default.html"), pageUrl, utc)
        assertEquals("102ND810", page.currentFolder)
        assertEquals(listOf("102ND810", "100DSCIM"), page.folders)
        assertEquals(6, page.files.size)
        val jpg = page.files.first { it.name == "_CYH5714.JPG" }
        assertEquals("DCIM/102ND810/_CYH5714.JPG", jpg.path)
        assertEquals("http://192.168.4.1/download?fname=_CYH5714.JPG&fdir=102ND810&folderFlag=0", jpg.url)
        assertTrue(jpg.thumbnailUrl!!.startsWith("http://192.168.4.1/thumbnail?fname=_CYH5714.JPG&fdir=102ND810"))
        // Single page on this capture: no pagination links.
        assertTrue(page.pageLinks.isEmpty())
    }

    @Test fun `thumbnail time parameter decodes as FAT timestamp matching the directory listing`() {
        val page = EzSharePhotoParser.parse(Fixtures.text("${Fixtures.HW}/photo-default.html"), pageUrl, utc)
        val jpg = page.files.first { it.name == "_CYH5716.JPG" }
        // dir-102nd810.html lists _CYH5716.JPG at 2026-12-6 5:37:56
        assertEquals(LocalDateTime.of(2026, 12, 6, 5, 37, 56).toInstant(utc).toEpochMilli(), jpg.modifiedAt)
    }

    @Test(expected = UnrecognizedResponseException::class)
    fun `directory listing is not a gallery`() {
        EzSharePhotoParser.parse(Fixtures.text("${Fixtures.HW}/publicdir-welcome.html"), pageUrl, utc)
    }

    @Test fun `pagination links for the same folder are discovered`() {
        val html = """<html><body><input type="hidden" name="fdir" value="100NIKON">
            <a href="download?fname=A.JPG&fdir=100NIKON&folderFlag=0">Download</a>
            <a href="photo?vtype=0&fdir=100NIKON&ftype=0&pid=2&devw=320&devh=356&folderFlag=0">2</a>
            <a href="photo?vtype=1&fdir=100NIKON&ftype=0&pid=1">Chinese</a>
            <a href="photo?vtype=0&fdir=..&ftype=0">evil</a>
            </body></html>"""
        val page = EzSharePhotoParser.parse(html, "http://192.168.4.1/photo?vtype=0&fdir=100NIKON&ftype=0".toHttpUrl(), utc)
        assertEquals(1, page.pageLinks.size)
        assertEquals("2", page.pageLinks.single().queryParameter("pid"))
        assertEquals(listOf("100NIKON"), page.folders)
    }
}
