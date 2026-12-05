package io.github.mrjohn6774.ezsync.core.protocol.ezshare

import io.github.mrjohn6774.ezsync.core.model.DirectoryListing
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.protocol.CardPaths
import io.github.mrjohn6774.ezsync.core.protocol.UnrecognizedResponseException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Parses the `GET /dir?dir=A:...` listing served by ez Share firmware. Observed format
 * (LZ1801 firmware, 2016-03-19), one row per entry inside `<pre>`:
 *
 * ```
 *    2026-12- 6    5:37:22       17843KB  <a href="http://192.168.4.1/download?file=DCIM%5C102ND810%5C_CYH5714.JPG"> _CYH5714.JPG</a>
 *    2013- 5- 8   16:23:10         &lt;DIR&gt;   <a href="dir?dir=A:%5CDCIM"> DCIM</a>
 * ```
 *
 * Dates are space-padded, sizes are rounded to KB, directory links may use 8.3 short names while
 * the link text shows the long name. The HTML is treated as untrusted input.
 */
object EzShareDirectoryParser {

    private val rowMeta = Regex(
        """(\d{4})-\s*(\d{1,2})-\s*(\d{1,2})\s+(\d{1,2}):\s*(\d{1,2}):\s*(\d{1,2})\s+(<DIR>|(\d+)\s*([KMG]?B))\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val totalEntries = Regex("""Total Entries:\s*(\d+)""")

    fun looksLikeListing(html: String): Boolean {
        val doc = Jsoup.parse(html)
        val pre = doc.selectFirst("pre") ?: return false
        val titled = doc.title().contains("Index of", ignoreCase = true) ||
            doc.select("h1").any { it.text().contains("Directory Index", ignoreCase = true) }
        return titled && (totalEntries.containsMatchIn(pre.text()) || pre.select("a[href]").isNotEmpty())
    }

    /**
     * @param pageUrl the URL the page was fetched from, used to resolve relative links.
     * @param listedPath the card path this listing is for ("" for root).
     */
    fun parse(
        html: String,
        pageUrl: HttpUrl,
        listedPath: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): DirectoryListing {
        if (!looksLikeListing(html)) {
            throw UnrecognizedResponseException("Not an ez Share directory listing", html.take(512))
        }
        val doc = Jsoup.parse(html, pageUrl.toString())
        val pre = doc.selectFirst("pre")!!
        val entries = mutableListOf<RemoteEntry>()
        val warnings = mutableListOf<String>()
        val listedKey = CardPaths.normalize(listedPath)
        var rowsSeen = 0

        for (a in pre.select("a[href]")) {
            // First line only: an unclosed tag can pull following rows into the link text.
            val name = a.wholeText().trim().lineSequence().first().trim()
            if (name.isEmpty() || name == "." || name == "..") { rowsSeen++; continue }
            rowsSeen++
            val meta = precedingText(a)
            val match = rowMeta.find(meta)
            if (match == null) {
                warnings += "Unparseable row for '$name': '${meta.trim().take(80)}'"
                continue
            }
            val url = pageUrl.resolve(a.attr("href"))
            if (url == null) {
                warnings += "Unresolvable link for '$name'"
                continue
            }
            val isDir = match.groupValues[7].equals("<DIR>", ignoreCase = true)
            val modified = parseTimestamp(match, zone)

            if (isDir) {
                val dirParam = url.queryParameter("dir")
                val path = dirParam?.let(CardPaths::fromDos) ?: CardPaths.join(listedPath, name)
                // Skip self/parent links even if labelled differently.
                val key = path.uppercase()
                if (key == listedKey || (listedKey.startsWith(key) && key.length < listedKey.length)) continue
                entries += RemoteEntry(
                    path = path, name = name, isDirectory = true, url = url.toString(),
                    modifiedAt = modified,
                )
            } else {
                val size = match.groupValues[8].toLongOrNull()?.let { it * unitMultiplier(match.groupValues[9]) }
                val fileParam = url.queryParameter("file")
                val path = fileParam?.let(CardPaths::fromDos)
                    ?: CardPaths.join(listedPath, url.queryParameter("fname") ?: name)
                entries += RemoteEntry(
                    path = path, name = name, isDirectory = false, url = url.toString(),
                    sizeBytes = size, sizeExact = match.groupValues[9].equals("B", ignoreCase = true),
                    modifiedAt = modified,
                )
            }
        }

        totalEntries.find(pre.text())?.groupValues?.get(1)?.toIntOrNull()?.let { expected ->
            if (expected != rowsSeen) warnings += "Card reported $expected entries, found $rowsSeen links"
        }
        return DirectoryListing(listedPath, entries, warnings)
    }

    private fun precedingText(a: Element): String {
        val sb = StringBuilder()
        var node = a.previousSibling()
        // Collect text back to the previous line break (the row start).
        while (node != null) {
            val text = when (node) {
                is TextNode -> node.wholeText
                // An unclosed <a> on the previous row swallows this row's metadata; recover it.
                is Element -> if (node.tagName() == "br") break else node.wholeText()
                else -> ""
            }
            val nl = text.lastIndexOf('\n')
            if (nl >= 0) { sb.insert(0, text.substring(nl + 1)); break }
            if (node is Element && node.tagName() == "a") break
            sb.insert(0, text)
            node = node.previousSibling()
        }
        return sb.toString()
    }

    private fun parseTimestamp(m: MatchResult, zone: ZoneId): Long? = try {
        val g = m.groupValues
        LocalDateTime.of(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toInt())
            .atZone(zone).toInstant().toEpochMilli()
    } catch (_: DateTimeException) {
        null
    }

    private fun unitMultiplier(unit: String): Long = when (unit.uppercase()) {
        "B" -> 1L
        "KB" -> 1024L
        "MB" -> 1024L * 1024
        "GB" -> 1024L * 1024 * 1024
        else -> 1024L
    }

    fun baseUrlOf(url: String): HttpUrl? = url.toHttpUrlOrNull()?.newBuilder()?.encodedPath("/")?.query(null)?.build()
}
