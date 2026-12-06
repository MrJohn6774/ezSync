package io.github.mrjohn6774.ezsync.core.storage

/**
 * Reads the EXIF orientation (tag 0x0112 in IFD0) from the first bytes of a JPEG.
 *
 * The card's `/thumbnail` endpoint returns the camera's embedded EXIF thumbnail, which has no
 * orientation of its own, so portrait shots appear sideways. The main image's IFD0 sits at the
 * very start of the file (APP1 is the first segment on Nikon bodies), so a few KB fetched with a
 * Range request are enough. Input comes from the card: every read is bounds-checked and anything
 * unexpected returns null.
 */
object JpegOrientation {

    /** Bytes to fetch from the start of a JPEG; IFD0 is well inside this on the D810. */
    const val PREFIX_BYTES = 8 * 1024

    /** EXIF orientation value 1..8, or null if not found. */
    fun parse(bytes: ByteArray): Int? {
        if (bytes.size < 4 || u8(bytes, 0) != 0xFF || u8(bytes, 1) != 0xD8) return null
        var pos = 2
        while (pos + 4 <= bytes.size) {
            if (u8(bytes, pos) != 0xFF) return null
            val marker = u8(bytes, pos + 1)
            if (marker == 0xFF) { pos++; continue } // fill byte
            if (marker == 0xDA || marker == 0xD9) return null // image data / end: no EXIF before it
            val length = (u8(bytes, pos + 2) shl 8) or u8(bytes, pos + 3) // includes the 2 length bytes
            if (length < 2) return null
            val body = pos + 4
            if (marker == 0xE1 && isExifHeader(bytes, body)) return readTiffOrientation(bytes, body + 6)
            pos = body + length - 2
        }
        return null
    }

    /** Clockwise rotation needed to show the image upright. Mirrored variants map to their rotation. */
    fun degrees(orientation: Int?): Int = when (orientation) {
        3, 4 -> 180
        5, 6 -> 90
        7, 8 -> 270
        else -> 0
    }

    private fun isExifHeader(b: ByteArray, at: Int): Boolean =
        at + 6 <= b.size && b[at] == 'E'.code.toByte() && b[at + 1] == 'x'.code.toByte() &&
            b[at + 2] == 'i'.code.toByte() && b[at + 3] == 'f'.code.toByte() && b[at + 4] == 0.toByte() && b[at + 5] == 0.toByte()

    private fun readTiffOrientation(b: ByteArray, tiff: Int): Int? {
        if (tiff + 8 > b.size) return null
        val little = when {
            u8(b, tiff) == 0x49 && u8(b, tiff + 1) == 0x49 -> true // "II"
            u8(b, tiff) == 0x4D && u8(b, tiff + 1) == 0x4D -> false // "MM"
            else -> return null
        }
        if (u16(b, tiff + 2, little) != 42) return null
        val ifd0 = tiff + u32(b, tiff + 4, little)
        if (ifd0 < tiff || ifd0 + 2 > b.size) return null
        val count = u16(b, ifd0, little)
        for (i in 0 until count) {
            val entry = ifd0 + 2 + i * 12
            if (entry + 12 > b.size) return null
            if (u16(b, entry, little) != 0x0112) continue
            if (u16(b, entry + 2, little) != 3) return null // must be SHORT
            return u16(b, entry + 8, little).takeIf { it in 1..8 }
        }
        return null
    }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF

    private fun u16(b: ByteArray, i: Int, little: Boolean) =
        if (little) u8(b, i) or (u8(b, i + 1) shl 8) else (u8(b, i) shl 8) or u8(b, i + 1)

    private fun u32(b: ByteArray, i: Int, little: Boolean): Int {
        val v = if (little) {
            u8(b, i).toLong() or (u8(b, i + 1).toLong() shl 8) or (u8(b, i + 2).toLong() shl 16) or (u8(b, i + 3).toLong() shl 24)
        } else {
            (u8(b, i).toLong() shl 24) or (u8(b, i + 1).toLong() shl 16) or (u8(b, i + 2).toLong() shl 8) or u8(b, i + 3).toLong()
        }
        return v.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }
}
