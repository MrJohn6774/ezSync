package io.github.mrjohn6774.ezsync.core.database

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import io.github.mrjohn6774.ezsync.core.model.ConnectMethod
import io.github.mrjohn6774.ezsync.core.model.DownloadStatus
import io.github.mrjohn6774.ezsync.core.model.FileKind
import io.github.mrjohn6774.ezsync.core.model.FolderOrganization
import io.github.mrjohn6774.ezsync.core.model.InitialPolicy
import io.github.mrjohn6774.ezsync.core.model.ProtocolType
import io.github.mrjohn6774.ezsync.core.model.SyncMode

/** Saved card. The Wi-Fi password is not stored here; see CredentialStore. */
@Entity(tableName = "card_profile")
data class CardProfile(
    @PrimaryKey val id: String,
    val displayName: String,
    val ssid: String,
    val bssid: String? = null,
    val host: String,
    val port: Int = 80,
    val protocolType: ProtocolType = ProtocolType.AUTO,
    val connectMethod: ConnectMethod = ConnectMethod.AUTO,
    val syncMode: SyncMode = SyncMode.JPEG_ONLY,
    /** Null until the user picks a policy on first connection (FR-05). */
    val initialPolicy: InitialPolicy? = null,
    val folderOrganization: FolderOrganization = FolderOrganization.PROFILE_CAPTURE_DATE,
    /** When the "only new photos" snapshot was taken; null = not yet taken. */
    val baselineAt: Long? = null,
    val lastConnectedAt: Long? = null,
    val createdAt: Long,
)

@Entity(
    tableName = "remote_file",
    foreignKeys = [ForeignKey(CardProfile::class, ["id"], ["cardProfileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["cardProfileId", "remoteIdentity"], unique = true), Index("cardProfileId", "remotePath")],
)
data class RemoteFile(
    @PrimaryKey val id: String,
    val cardProfileId: String,
    val remotePath: String,
    val downloadUrl: String,
    val thumbnailUrl: String? = null,
    val filename: String,
    val sizeBytes: Long? = null,
    val sizeExact: Boolean = false,
    val modifiedAt: Long? = null,
    val mimeType: String? = null,
    val extension: String,
    val discoveredAt: Long,
    val remoteIdentity: String,
) {
    val kind: FileKind get() = FileKind.of(filename)
}

@Entity(
    tableName = "imported_file",
    foreignKeys = [ForeignKey(CardProfile::class, ["id"], ["cardProfileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["cardProfileId", "remoteIdentity"], unique = true), Index("importedAt"), Index("remoteFileId")],
)
data class ImportedFile(
    @PrimaryKey val id: String,
    val remoteFileId: String? = null,
    val cardProfileId: String,
    val remoteIdentity: String,
    val originalFilename: String,
    val localUri: String,
    val relativePath: String? = null,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val capturedAt: Long? = null,
    val importedAt: Long,
    /** Set when the user deleted the local copy; the identity stays "imported" so it isn't re-downloaded. */
    val localDeleted: Boolean = false,
)

/** An imported file with the card path it came from (null for files with no card record). */
data class ImportedWithPath(
    @Embedded val file: ImportedFile,
    val remotePath: String?,
)

/** An imported file with the card location it came from. */
data class ImportedWithSource(
    @Embedded val file: ImportedFile,
    val remotePath: String,
    val remoteDownloadUrl: String,
    val remoteSizeBytes: Long?,
    val remoteSizeExact: Boolean,
    val remoteModifiedAt: Long?,
)

@Entity(
    tableName = "download_task",
    foreignKeys = [ForeignKey(RemoteFile::class, ["id"], ["remoteFileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["remoteFileId"], unique = true), Index("status"), Index("cardProfileId")],
)
data class DownloadTask(
    @PrimaryKey val id: String,
    val remoteFileId: String,
    val cardProfileId: String,
    val status: DownloadStatus,
    val bytesDownloaded: Long = 0,
    val totalBytes: Long? = null,
    val retryCount: Int = 0,
    /** Pending MediaStore URI while a transfer is in progress; removed on failure/recovery. */
    val temporaryLocation: String? = null,
    val errorMessage: String? = null,
    /** User-requested downloads run before automatic ones. */
    val manual: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

data class TaskWithFile(
    @Embedded val task: DownloadTask,
    @Relation(parentColumn = "remoteFileId", entityColumn = "id")
    val file: RemoteFile,
)

@Entity(
    tableName = "sync_session",
    foreignKeys = [ForeignKey(CardProfile::class, ["id"], ["cardProfileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("cardProfileId")],
)
data class SyncSession(
    @PrimaryKey val id: String,
    val cardProfileId: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val syncMode: SyncMode,
    val initialImportPolicy: InitialPolicy,
    val importedCount: Int = 0,
    val failedCount: Int = 0,
    val transferredBytes: Long = 0,
)

/** Files present on the card when "only new photos" was chosen. Never auto-imported. */
@Entity(
    tableName = "baseline_entry",
    primaryKeys = ["cardProfileId", "remoteIdentity"],
    foreignKeys = [ForeignKey(CardProfile::class, ["id"], ["cardProfileId"], onDelete = ForeignKey.CASCADE)],
)
data class BaselineEntry(
    val cardProfileId: String,
    val remoteIdentity: String,
    val remotePath: String,
    val capturedAt: Long,
)
