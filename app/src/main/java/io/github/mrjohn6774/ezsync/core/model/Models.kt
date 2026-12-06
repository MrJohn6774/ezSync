package io.github.mrjohn6774.ezsync.core.model

/** Broad media category, derived from the file extension. */
enum class FileKind {
    JPEG, RAW, VIDEO, OTHER;

    companion object {
        private val jpeg = setOf("jpg", "jpeg")
        private val raw = setOf(
            "nef", "nrw", "cr2", "cr3", "crw", "arw", "srf", "sr2", "raf", "orf", "rw2", "pef",
            "dng", "srw", "x3f", "3fr", "iiq", "rwl", "erf", "mef", "mos", "kdc", "dcr",
        )
        private val video = setOf("mov", "mp4", "avi", "mts", "m2ts", "m4v", "3gp")

        fun of(filename: String): FileKind = when (extensionOf(filename)) {
            in jpeg -> JPEG
            in raw -> RAW
            in video -> VIDEO
            else -> OTHER
        }

        fun extensionOf(filename: String): String =
            filename.substringAfterLast('.', missingDelimiterValue = "").lowercase()

        fun mimeTypeOf(filename: String): String = when (extensionOf(filename)) {
            "jpg", "jpeg" -> "image/jpeg"
            "nef", "nrw" -> "image/x-nikon-nef"
            "cr2" -> "image/x-canon-cr2"
            "cr3" -> "image/x-canon-cr3"
            "arw" -> "image/x-sony-arw"
            "raf" -> "image/x-fuji-raf"
            "orf" -> "image/x-olympus-orf"
            "rw2" -> "image/x-panasonic-rw2"
            "dng" -> "image/x-adobe-dng"
            "mov" -> "video/quicktime"
            "mp4", "m4v" -> "video/mp4"
            "avi" -> "video/x-msvideo"
            "mts", "m2ts" -> "video/mp2t"
            "3gp" -> "video/3gpp"
            else -> "application/octet-stream"
        }
    }
}

/**
 * A file or directory as reported by the card.
 *
 * [path] is the card-side path normalised to forward slashes without a drive prefix, e.g.
 * `DCIM/102ND810/_CYH5714.JPG`. It is derived from the card's own URLs, which may use 8.3 short
 * names, so it can differ from [name] (the human-readable label shown by the card).
 */
data class RemoteEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    /** Absolute URL to list (directories) or download (files), exactly as provided by the card. */
    val url: String,
    val thumbnailUrl: String? = null,
    /** Size in bytes. May be rounded (see [sizeExact]). */
    val sizeBytes: Long? = null,
    val sizeExact: Boolean = false,
    /** Camera-local modification time interpreted in the device's time zone, epoch millis. */
    val modifiedAt: Long? = null,
) {
    val kind: FileKind get() = if (isDirectory) FileKind.OTHER else FileKind.of(name)
    val parentPath: String get() = path.substringBeforeLast('/', missingDelimiterValue = "")
    val parentName: String get() = parentPath.substringAfterLast('/')
}

data class DirectoryListing(
    val path: String,
    val entries: List<RemoteEntry>,
    /** Rows that looked like entries but could not be parsed. Reported to diagnostics. */
    val parseWarnings: List<String> = emptyList(),
)

/** What the detected firmware adapter can actually do. The UI hides what is not supported. */
data class CardCapabilities(
    val directoryBrowsing: Boolean = false,
    val thumbnails: Boolean = false,
    val rawDiscovery: Boolean = false,
    val rawDownload: Boolean = false,
    val videoDownload: Boolean = false,
    val exactFileSize: Boolean = false,
    val remoteTimestamps: Boolean = false,
    /** Range requests observed to return valid 206 responses on this card. */
    val httpRange: Boolean = false,
    val pagination: Boolean = false,
)

enum class ProtocolType { AUTO, EZSHARE_DIRECTORY, EZSHARE_PHOTO, MOCK }

enum class SyncMode(val label: String) {
    MANUAL("Manual"),
    JPEG_ONLY("JPEG only"),
    RAW_ONLY("RAW only"),
    RAW_AND_JPEG("RAW + JPEG"),
    ALL_MEDIA("All media");

    fun accepts(kind: FileKind): Boolean = when (this) {
        MANUAL -> false
        JPEG_ONLY -> kind == FileKind.JPEG
        RAW_ONLY -> kind == FileKind.RAW
        RAW_AND_JPEG -> kind == FileKind.JPEG || kind == FileKind.RAW
        ALL_MEDIA -> kind != FileKind.OTHER
    }
}

enum class InitialPolicy(val label: String, val description: String) {
    IMPORT_ALL("Import everything", "Import all existing eligible photos on the card, then keep syncing."),
    NEW_ONLY("Only new photos", "Ignore what is already on the card. Import photos taken from now on."),
    BROWSE_ONLY("Browse only", "Don't import automatically. Pick photos manually."),
}

enum class ConnectMethod(val label: String) {
    /** Use a Wi-Fi network the phone already has up (main or secondary). Never changes Wi-Fi. */
    AUTO("Connected Wi-Fi"),

    /** Older name for [AUTO], kept so stored profiles still load. Behaves exactly like [AUTO]. */
    MANUAL("Connected Wi-Fi"),

    /** Ask Android to join the card (WifiNetworkSpecifier). May replace the current Wi-Fi. */
    ASSISTED("Request connection");

    companion object {
        /** Choices offered in the profile editor. */
        val selectable = listOf(AUTO, ASSISTED)
    }
}

enum class FolderOrganization(val label: String) {
    PROFILE_CAPTURE_DATE("Profile / capture date"),
    PROFILE_IMPORT_DATE("Profile / import date"),
    PROFILE_CAMERA_FOLDER("Profile / camera folder"),
    CAPTURE_DATE("Capture date"),
    FLAT("Flat"),
}

enum class DownloadStatus {
    DISCOVERED, WAITING_FOR_STABILITY, QUEUED, DOWNLOADING, VERIFYING,
    COMPLETED, INTERRUPTED, FAILED, CANCELLED;

    val isActive: Boolean get() = this == DOWNLOADING || this == VERIFYING
    val isPending: Boolean get() = this == DISCOVERED || this == WAITING_FOR_STABILITY || this == QUEUED || this == INTERRUPTED
    val isTerminal: Boolean get() = this == COMPLETED || this == FAILED || this == CANCELLED
}
