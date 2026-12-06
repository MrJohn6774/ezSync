package io.github.mrjohn6774.ezsync.core.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.mrjohn6774.ezsync.core.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface CardProfileDao {
    @Query("SELECT * FROM card_profile ORDER BY createdAt")
    fun observeAll(): Flow<List<CardProfile>>

    @Query("SELECT * FROM card_profile WHERE id = :id")
    fun observe(id: String): Flow<CardProfile?>

    @Query("SELECT * FROM card_profile WHERE id = :id")
    suspend fun get(id: String): CardProfile?

    @Query("SELECT COUNT(*) FROM card_profile")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(profile: CardProfile)

    @Delete
    suspend fun delete(profile: CardProfile)

    @Query("UPDATE card_profile SET lastConnectedAt = :at WHERE id = :id")
    suspend fun markConnected(id: String, at: Long)
}

@Dao
interface RemoteFileDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(file: RemoteFile): Long

    @Query("SELECT * FROM remote_file WHERE cardProfileId = :profileId AND remoteIdentity = :identity")
    suspend fun byIdentity(profileId: String, identity: String): RemoteFile?

    @Query("SELECT * FROM remote_file WHERE id = :id")
    suspend fun get(id: String): RemoteFile?

    @Query("UPDATE remote_file SET downloadUrl = :url, thumbnailUrl = :thumb WHERE id = :id")
    suspend fun updateUrls(id: String, url: String, thumb: String?)
}

@Dao
interface ImportedFileDao {
    @Query("SELECT * FROM imported_file WHERE localDeleted = 0 ORDER BY COALESCE(capturedAt, importedAt) DESC, importedAt DESC")
    fun observeAll(): Flow<List<ImportedFile>>

    @Query(
        """SELECT imported_file.*, remote_file.remotePath AS remotePath
        FROM imported_file LEFT JOIN remote_file ON remote_file.id = imported_file.remoteFileId
        WHERE imported_file.localDeleted = 0 AND imported_file.mimeType = 'image/jpeg'
        ORDER BY imported_file.importedAt DESC LIMIT :limit""",
    )
    fun observeRecentJpegs(limit: Int): Flow<List<ImportedWithPath>>

    @Query("SELECT remoteIdentity FROM imported_file WHERE cardProfileId = :profileId")
    fun observeIdentities(profileId: String): Flow<List<String>>

    @Query("SELECT remoteIdentity FROM imported_file WHERE cardProfileId = :profileId")
    suspend fun identities(profileId: String): List<String>

    /** Imported earlier, then deleted from the phone. Still counted by [identities] so auto-sync skips them. */
    @Query("SELECT remoteIdentity FROM imported_file WHERE cardProfileId = :profileId AND localDeleted = 1")
    fun observeDeletedIdentities(profileId: String): Flow<List<String>>

    /** Files still on the phone, with the card path each came from. */
    @Query(
        """SELECT imported_file.*, remote_file.remotePath AS remotePath, remote_file.downloadUrl AS remoteDownloadUrl,
            remote_file.sizeBytes AS remoteSizeBytes, remote_file.sizeExact AS remoteSizeExact,
            remote_file.modifiedAt AS remoteModifiedAt
        FROM imported_file JOIN remote_file ON remote_file.id = imported_file.remoteFileId
        WHERE imported_file.cardProfileId = :profileId AND imported_file.localDeleted = 0""",
    )
    fun observeOnPhoneWithSource(profileId: String): Flow<List<ImportedWithSource>>

    @Query("SELECT * FROM imported_file WHERE cardProfileId = :profileId AND remoteIdentity = :identity")
    suspend fun byIdentity(profileId: String, identity: String): ImportedFile?

    @Query("SELECT * FROM imported_file WHERE id = :id")
    suspend fun get(id: String): ImportedFile?

    @Upsert
    suspend fun upsert(file: ImportedFile)

    @Query("UPDATE imported_file SET localDeleted = 1 WHERE id = :id")
    suspend fun markLocalDeleted(id: String)

    @Query("SELECT COUNT(*) FROM imported_file WHERE importedAt >= :since")
    fun observeCountSince(since: Long): Flow<Int>
}

@Dao
interface DownloadTaskDao {
    @Transaction
    @Query("SELECT * FROM download_task ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<TaskWithFile>>

    @Query("SELECT COUNT(*) FROM download_task WHERE status IN ('QUEUED','INTERRUPTED','DOWNLOADING','VERIFYING','WAITING_FOR_STABILITY','DISCOVERED')")
    fun observePendingCount(): Flow<Int>

    @Transaction
    @Query("""SELECT * FROM download_task WHERE cardProfileId = :profileId AND status IN ('QUEUED','INTERRUPTED')
              ORDER BY manual DESC, createdAt ASC LIMIT 1""")
    suspend fun nextRunnable(profileId: String): TaskWithFile?

    @Query("SELECT COUNT(*) FROM download_task WHERE cardProfileId = :profileId AND status IN ('QUEUED','INTERRUPTED')")
    suspend fun runnableCount(profileId: String): Int

    @Query("SELECT * FROM download_task WHERE remoteFileId = :remoteFileId")
    suspend fun byRemoteFile(remoteFileId: String): DownloadTask?

    @Query("SELECT * FROM download_task WHERE id = :id")
    suspend fun get(id: String): DownloadTask?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(task: DownloadTask): Long

    @Upsert
    suspend fun upsert(task: DownloadTask)

    @Query("SELECT f.remoteIdentity FROM download_task t JOIN remote_file f ON f.id = t.remoteFileId WHERE t.cardProfileId = :profileId AND t.status NOT IN ('COMPLETED','CANCELLED','FAILED')")
    fun observeOpenIdentities(profileId: String): Flow<List<String>>

    @Query("SELECT * FROM download_task WHERE status IN ('DOWNLOADING','VERIFYING')")
    suspend fun inFlight(): List<DownloadTask>

    @Query("UPDATE download_task SET status = :status, errorMessage = :error, updatedAt = :at WHERE id = :id")
    suspend fun setStatus(id: String, status: DownloadStatus, error: String?, at: Long)

    @Query("UPDATE download_task SET status = 'QUEUED', retryCount = 0, errorMessage = NULL, updatedAt = :at WHERE status IN ('FAILED','INTERRUPTED')")
    suspend fun retryAllFailed(at: Long)

    @Query("DELETE FROM download_task WHERE status IN ('COMPLETED','CANCELLED')")
    suspend fun clearFinished()
}

@Dao
interface SyncSessionDao {
    @Insert
    suspend fun insert(session: SyncSession)

    @Upsert
    suspend fun upsert(session: SyncSession)

    @Query("SELECT * FROM sync_session WHERE id = :id")
    suspend fun get(id: String): SyncSession?

    @Query("UPDATE sync_session SET endedAt = :at WHERE endedAt IS NULL")
    suspend fun closeOpenSessions(at: Long)
}

@Dao
interface BaselineDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entries: List<BaselineEntry>)

    @Query("SELECT remoteIdentity FROM baseline_entry WHERE cardProfileId = :profileId")
    suspend fun identities(profileId: String): List<String>

    @Query("SELECT COUNT(*) FROM baseline_entry WHERE cardProfileId = :profileId")
    suspend fun count(profileId: String): Int

    @Query("DELETE FROM baseline_entry WHERE cardProfileId = :profileId")
    suspend fun clear(profileId: String)
}
