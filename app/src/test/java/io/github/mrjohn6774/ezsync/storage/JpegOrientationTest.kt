package io.github.mrjohn6774.ezsync.storage

import io.github.mrjohn6774.ezsync.Fixtures
import io.github.mrjohn6774.ezsync.SyntheticJpeg
import io.github.mrjohn6774.ezsync.core.storage.JpegOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JpegOrientationTest {

    private fun jpeg(orientation: Int?, littleEndian: Boolean = true, leading: ByteArray = ByteArray(0), extraEntriesBefore: Int = 0) =
        SyntheticJpeg.prefix(orientation, littleEndian, leading, extraEntriesBefore)

    @Test fun `reads orientation in little and big endian`() {
        for (o in 1..8) {
            assertEquals(o, JpegOrientation.parse(jpeg(o, littleEndian = true)))
            assertEquals(o, JpegOrientation.parse(jpeg(o, littleEndian = false)))
        }
    }

    @Test fun `finds the tag after other IFD0 entries and after other segments`() {
        val app0 = byteArrayOf(0xFF.toByte(), 0xE0.toByte(), 0, 6, 0x4A, 0x46, 0x49, 0x46)
        assertEquals(6, JpegOrientation.parse(jpeg(6, extraEntriesBefore = 5, leading = app0)))
    }

    @Test fun `missing tag, truncated or non-jpeg input gives null`() {
        assertNull(JpegOrientation.parse(jpeg(null)))
        val full = jpeg(8)
        for (cut in listOf(0, 1, 3, 10, 20, full.size - 20)) assertNull("cut at $cut", JpegOrientation.parse(full.copyOf(cut)))
        assertNull(JpegOrientation.parse("<html>404</html>".toByteArray()))
    }

    @Test fun `out of range values and corrupt offsets are rejected`() {
        assertNull(JpegOrientation.parse(jpeg(0)))
        assertNull(JpegOrientation.parse(jpeg(9)))
        val corrupt = jpeg(6).also { it[2 + 4 + 6 + 4] = 0x7F } // IFD0 offset far beyond the buffer
        assertNull(JpegOrientation.parse(corrupt))
    }

    @Test fun `real camera EXIF thumbnail has no orientation of its own`() {
        // Hardware capture: what /thumbnail returns, the reason this parser exists.
        assertNull(JpegOrientation.parse(Fixtures.bytes("${Fixtures.HW}/thumbnail-jpg.jpg")))
    }

    @Test fun `degrees map rotation and mirrored variants`() {
        assertEquals(listOf(0, 0, 180, 180, 90, 90, 270, 270, 0), listOf(1, 2, 3, 4, 5, 6, 7, 8, null).map(JpegOrientation::degrees))
    }
}
