package io.github.mrjohn6774.ezsync.core.storage

import io.github.mrjohn6774.ezsync.core.model.FolderOrganization
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Turns untrusted card names into safe local names and paths (spec 12: no traversal). */
object FileNames {
    private val forbidden = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** Safe single file name. Keeps the original where possible (FR-08). */
    fun sanitizeFileName(name: String, fallback: String = "photo"): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        var cleaned = forbidden.replace(base, "_").trim().trimEnd('.')
        while (cleaned.startsWith(".")) cleaned = cleaned.removePrefix(".")
        if (cleaned.isEmpty() || cleaned.all { it == '_' }) cleaned = fallback
        return cleaned.take(120)
    }

    /** Safe single folder segment, e.g. a profile name: "Nikon D810" -> "Nikon-D810". */
    fun sanitizeSegment(segment: String, fallback: String = "Camera"): String {
        val cleaned = forbidden.replace(segment, "")
            .replace(Regex("""\s+"""), "-")
            .replace("..", "")
            .trim('.', '-', ' ')
        return cleaned.ifEmpty { fallback }.take(60)
    }

    fun isSafeFileName(name: String): Boolean = sanitizeFileName(name, fallback = "\u0000") == name

    /**
     * Relative path under the collection root, ending with '/', e.g.
     * `Pictures/ezSync/Nikon-D810/2026-12-06/`.
     */
    fun relativePath(
        root: String,
        organization: FolderOrganization,
        profileName: String,
        capturedAt: Long?,
        importedAt: Long,
        cameraFolder: String?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val profile = sanitizeSegment(profileName)
        fun date(t: Long) = dateFormat.format(Instant.ofEpochMilli(t).atZone(zone))
        val captureDate = date(capturedAt ?: importedAt)
        val parts = when (organization) {
            FolderOrganization.PROFILE_CAPTURE_DATE -> listOf(profile, captureDate)
            FolderOrganization.PROFILE_IMPORT_DATE -> listOf(profile, date(importedAt))
            FolderOrganization.PROFILE_CAMERA_FOLDER -> listOf(profile, sanitizeSegment(cameraFolder ?: "", "Card"))
            FolderOrganization.CAPTURE_DATE -> listOf(captureDate)
            FolderOrganization.FLAT -> emptyList()
        }
        return (listOf(root.trim('/')) + parts).joinToString("/", postfix = "/")
    }
}
