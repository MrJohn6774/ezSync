package io.github.mrjohn6774.ezsync.core.protocol.ezshare

import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.protocol.UnrecognizedResponseException
import okhttp3.HttpUrl
import org.jsoup.Jsoup
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Parses the ez Share photo-gallery page (`GET /photo?...`). Everything is discovered from the
 * page itself: the current folder (hidden `fdir` input), other folders (`photo?...fdir=X` links),
 * files (`download?fname=..&fdir=..` links), thumbnails (`thumbnail?...` images) and pagination
 * (further `photo?` links for the same folder with a different `pid`).
 *
 * The page exposes no file sizes. The `time` parameter on thumbnail URLs is a packed FAT
 * date/time (verified against the directory listing of the same card).
 */
object EzSharePhotoParser {

    data class Page(
        val currentFolder: String?,
        val folders: List<String>,
        val files: List<RemoteEntry>,
        val pageLinks: List<HttpUrl>,
    )

    fun looksLikeGallery(html: String): Boolean {
        val doc = Jsoup.parse(html)
        return doc.select("a[href*=download?], img[src*=thumbnail?], a[href*=photo?]").isNotEmpty() &&
            doc.select("a[href]").any { it.attr("href").contains("fdir=") }
    }

    fun parse(html: String, pageUrl: HttpUrl, zone: ZoneId = ZoneId.systemDefault()): Page {
        if (!looksLikeGallery(html)) {
            throw UnrecognizedResponseException("Not an ez Share photo gallery page", html.take(512))
        }
        val doc = Jsoup.parse(html, pageUrl.toString())
        val current = doc.selectFirst("input[name=fdir]")?.attr("value")?.takeIf { it.isNotBlank() }
            ?: pageUrl.queryParameter("fdir")

        // Thumbnails keyed by fname+fdir so files can be matched up.
        val thumbs = mutableMapOf<Pair<String, String>, HttpUrl>()
        for (img in doc.select("img[src*=thumbnail?]")) {
            val u = pageUrl.resolve(img.attr("src")) ?: continue
            val f = u.queryParameter("fname") ?: continue
            val d = u.queryParameter("fdir") ?: continue
            thumbs[f.uppercase() to d.uppercase()] = u
        }

        val files = LinkedHashMap<String, RemoteEntry>()
        for (a in doc.select("a[href]")) {
            val u = pageUrl.resolve(a.attr("href")) ?: continue
            if (u.encodedPath != "/download") continue
            val fname = u.queryParameter("fname") ?: continue
            val fdir = u.queryParameter("fdir") ?: continue
            if (!isSafeName(fname) || !isSafeName(fdir)) continue
            val thumb = thumbs[fname.uppercase() to fdir.uppercase()]
            val modified = thumb?.queryParameter("time")?.toLongOrNull()?.let { decodeFatDateTime(it, zone) }
            val path = "DCIM/$fdir/$fname"
            files.putIfAbsent(path.uppercase(), RemoteEntry(
                path = path, name = fname, isDirectory = false, url = u.toString(),
                thumbnailUrl = thumb?.toString(), modifiedAt = modified,
            ))
        }

        val folders = linkedSetOf<String>()
        current?.let(folders::add)
        val pages = mutableListOf<HttpUrl>()
        for (a in doc.select("a[href]")) {
            val u = pageUrl.resolve(a.attr("href")) ?: continue
            if (u.encodedPath != "/photo") continue
            if (u.queryParameter("vtype") == "1") continue // language switch
            val fdir = u.queryParameter("fdir") ?: continue
            if (!isSafeName(fdir)) continue
            if (fdir.equals(current, ignoreCase = true)) {
                if (u.queryParameter("pid") != null && u.queryParameter("ftype") == pageUrl.queryParameter("ftype")) pages += u
            } else {
                folders += fdir
            }
        }
        return Page(current, folders.toList(), files.values.toList(), pages.distinct())
    }

    /** Decodes a FAT packed timestamp: high word = date, low word = time (2-second resolution). */
    fun decodeFatDateTime(packed: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val date = ((packed shr 16) and 0xFFFF).toInt()
        val time = (packed and 0xFFFF).toInt()
        return try {
            LocalDateTime.of(
                1980 + (date shr 9), (date shr 5) and 0x0F, date and 0x1F,
                time shr 11, (time shr 5) and 0x3F, (time and 0x1F) * 2,
            ).atZone(zone).toInstant().toEpochMilli()
        } catch (_: DateTimeException) {
            null
        }
    }

    private fun isSafeName(s: String) = s.isNotBlank() && s.none { it == '/' || it == '\\' } && s != "." && s != ".."
}
