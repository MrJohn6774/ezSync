package io.github.mrjohn6774.ezsync.core.protocol

/**
 * Card paths are kept as forward-slash paths without drive prefix (`DCIM/102ND810/X.JPG`).
 * ez Share firmware uses DOS paths (`A:\DCIM\102ND810`).
 */
object CardPaths {
    fun fromDos(dosPath: String): String = dosPath
        .replace('\\', '/')
        .replace(Regex("^[A-Za-z]:"), "")
        .split('/')
        .filter { it.isNotEmpty() && it != "." }
        .joinToString("/")

    /** Percent-encoded DOS path suitable for a `dir=` query value, e.g. `A:%5CDCIM%5C102ND810`. */
    fun toEncodedDosQuery(path: String?): String {
        val segments = path.orEmpty().split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return "A:"
        return "A:%5C" + segments.joinToString("%5C") { encodeSegment(it) }
    }

    fun join(parent: String, name: String): String =
        if (parent.isEmpty()) name else "$parent/$name"

    /** Comparison key: FAT is case-insensitive. */
    fun normalize(path: String): String = fromDos(path).uppercase()

    private fun encodeSegment(segment: String): String = buildString {
        for (b in segment.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xff
            val ch = c.toChar()
            if (ch.isLetterOrDigit() && c < 0x80 || ch in "-_.~!$()*+,;=@'") append(ch)
            else append('%').append("%02X".format(c))
        }
    }
}
