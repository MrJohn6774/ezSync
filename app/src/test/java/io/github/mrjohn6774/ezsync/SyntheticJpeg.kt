package io.github.mrjohn6774.ezsync

import java.io.ByteArrayOutputStream

/**
 * Synthetic JPEG prefixes (built here, not captured from hardware): SOI, optional segments,
 * then an APP1 Exif segment with a minimal TIFF IFD0, then a DQT-like segment.
 */
object SyntheticJpeg {
    fun prefix(orientation: Int?, littleEndian: Boolean = true, leading: ByteArray = ByteArray(0), extraEntriesBefore: Int = 0): ByteArray {
        val tiff = ByteArrayOutputStream()
        fun w16(v: Int) = if (littleEndian) { tiff.write(v and 0xFF); tiff.write(v shr 8 and 0xFF) } else { tiff.write(v shr 8 and 0xFF); tiff.write(v and 0xFF) }
        fun w32(v: Int) = if (littleEndian) { w16(v and 0xFFFF); w16(v ushr 16) } else { w16(v ushr 16); w16(v and 0xFFFF) }
        tiff.write(if (littleEndian) byteArrayOf(0x49, 0x49) else byteArrayOf(0x4D, 0x4D))
        w16(42); w32(8)
        val entries = extraEntriesBefore + if (orientation != null) 1 else 0
        w16(entries)
        repeat(extraEntriesBefore) { i -> w16(0x0100 + i); w16(4); w32(1); w32(0) } // ImageWidth, ImageLength… (LONG)
        if (orientation != null) { w16(0x0112); w16(3); w32(1); w16(orientation); w16(0) }
        w32(0) // next IFD
        val exif = byteArrayOf(0x45, 0x78, 0x69, 0x66, 0, 0) + tiff.toByteArray()
        val len = exif.size + 2
        return byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + leading +
            byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), len.toByte()) + exif +
            byteArrayOf(0xFF.toByte(), 0xDB.toByte(), 0, 4, 0, 0) // a following segment
    }

    /** A "file" of [size] bytes that starts with a prefix carrying [orientation]. */
    fun file(orientation: Int?, size: Int): ByteArray = prefix(orientation).copyOf(size)
}
