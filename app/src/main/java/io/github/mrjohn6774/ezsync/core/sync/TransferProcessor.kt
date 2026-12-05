package io.github.mrjohn6774.ezsync.core.sync

import androidx.core.net.toUri
import android.content.Context
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.room.withTransaction
import io.github.mrjohn6774.ezsync.core.database.AppDatabase
import io.github.mrjohn6774.ezsync.core.database.CardProfile
import io.github.mrjohn6774.ezsync.core.database.DownloadTask
import io.github.mrjohn6774.ezsync.core.database.ImportedFile
import io.github.mrjohn6774.ezsync.core.database.RemoteFile
import io.github.mrjohn6774.ezsync.core.diagnostics.DiagnosticsLog
import io.github.mrjohn6774.ezsync.core.model.DownloadStatus
import io.github.mrjohn6774.ezsync.core.model.FileKind
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.network.ActiveCard
import io.github.mrjohn6774.ezsync.core.protocol.CardHttpException
import io.github.mrjohn6774.ezsync.core.storage.FileNames
import io.github.mrjohn6774.ezsync.core.storage.InsufficientStorageException
import io.github.mrjohn6774.ezsync.core.storage.MediaStorePublisher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/** Live progress of the transfer in flight. */
data class TransferProgress(
    val taskId: String,
    val filename: String,
    val bytes: Long,
    val total: Long?,
    val bytesPerSecond: Double,
) {
    val fraction: Float? get() = total?.takeIf { it > 0 }?.let { (bytes.toDouble() / it).toFloat().coerceIn(0f, 1f) }
    val etaSeconds: Long? get() = total?.let { t -> if (bytesPerSecond > 1) ((t - bytes) / bytesPerSecond).toLong() else null }
}

sealed interface ProcessOutcome {
    data object NoWork : ProcessOutcome
    data class Imported(val file: ImportedFile, val bytes: Long) : ProcessOutcome
    data class FileFailed(val message: String) : ProcessOutcome
    /** The card stopped answering. The task is kept (INTERRUPTED) for when it comes back. */
    data class ConnectionError(val error: IOException) : ProcessOutcome
    data class StorageFull(val message: String) : ProcessOutcome
}

/**
 * Persistent download queue (FR-07). One file at a time; state lives in Room so a killed
 * process resumes cleanly: in-flight tasks become INTERRUPTED and their pending MediaStore
 * items are deleted on next start.
 */
class TransferProcessor(
    private val context: Context,
    private val db: AppDatabase,
    private val publisher: MediaStorePublisher,
    private val log: DiagnosticsLog,
) {
    private val _progress = MutableStateFlow<TransferProgress?>(null)
    val progress: StateFlow<TransferProgress?> = _progress.asStateFlow()

    /** Queues [entries]. Returns how many new tasks were created or re-queued. */
    suspend fun enqueue(profile: CardProfile, entries: List<RemoteEntry>, manual: Boolean): Int {
        var added = 0
        val now = System.currentTimeMillis()
        for (entry in entries) {
            if (entry.isDirectory) continue
            val identity = RemoteIdentity.of(profile.id, entry)
            val imported = db.importedFiles().byIdentity(profile.id, identity)
            // Already imported: only a manual request may re-download it, and only if the local copy is gone.
            if (imported != null && !(manual && (imported.localDeleted || !publisher.exists(imported.localUri.toUri())))) continue

            val remote = upsertRemote(profile.id, entry, identity, now)
            val existing = db.tasks().byRemoteFile(remote.id)
            when {
                existing == null -> {
                    db.tasks().insertIgnore(DownloadTask(
                        id = UUID.randomUUID().toString(), remoteFileId = remote.id, cardProfileId = profile.id,
                        status = DownloadStatus.QUEUED, totalBytes = entry.sizeBytes, manual = manual,
                        createdAt = now, updatedAt = now,
                    ))
                    added++
                }
                existing.status.isTerminal && (manual || existing.status == DownloadStatus.COMPLETED) -> {
                    db.tasks().upsert(existing.copy(status = DownloadStatus.QUEUED, retryCount = 0, errorMessage = null,
                        bytesDownloaded = 0, manual = manual, updatedAt = now))
                    added++
                }
            }
        }
        return added
    }

    private suspend fun upsertRemote(profileId: String, entry: RemoteEntry, identity: String, now: Long): RemoteFile {
        db.remoteFiles().byIdentity(profileId, identity)?.let { found ->
            if (found.downloadUrl != entry.url || found.thumbnailUrl != entry.thumbnailUrl) {
                db.remoteFiles().updateUrls(found.id, entry.url, entry.thumbnailUrl)
            }
            return found.copy(downloadUrl = entry.url, thumbnailUrl = entry.thumbnailUrl)
        }
        val rf = RemoteFile(
            id = UUID.randomUUID().toString(), cardProfileId = profileId, remotePath = entry.path,
            downloadUrl = entry.url, thumbnailUrl = entry.thumbnailUrl, filename = entry.name,
            sizeBytes = entry.sizeBytes, sizeExact = entry.sizeExact, modifiedAt = entry.modifiedAt,
            mimeType = FileKind.mimeTypeOf(entry.name), extension = FileKind.extensionOf(entry.name),
            discoveredAt = now, remoteIdentity = identity,
        )
        db.remoteFiles().insertIgnore(rf)
        return db.remoteFiles().byIdentity(profileId, identity) ?: rf
    }

    /** Called at app start: nothing can be in flight, so clean up what a killed process left. */
    suspend fun recoverInterrupted() {
        val now = System.currentTimeMillis()
        for (t in db.tasks().inFlight()) {
            t.temporaryLocation?.let { publisher.delete(it.toUri()) }
            db.tasks().upsert(t.copy(status = DownloadStatus.INTERRUPTED, temporaryLocation = null,
                bytesDownloaded = 0, errorMessage = "Interrupted (app stopped)", updatedAt = now))
            log.warn(TAG, "Recovered interrupted task ${t.id}")
        }
    }

    suspend fun processNext(card: ActiveCard, maxRetries: Int): ProcessOutcome {
        val next = db.tasks().nextRunnable(card.profile.id) ?: return ProcessOutcome.NoWork
        val task = next.task
        val file = next.file
        val entry = RemoteEntry(
            path = file.remotePath, name = file.filename, isDirectory = false, url = file.downloadUrl,
            thumbnailUrl = file.thumbnailUrl, sizeBytes = file.sizeBytes, sizeExact = file.sizeExact,
            modifiedAt = file.modifiedAt,
        )
        val kind = FileKind.of(file.filename)
        val now = System.currentTimeMillis()

        try {
            publisher.ensureSpace(file.sizeBytes)
        } catch (e: InsufficientStorageException) {
            db.tasks().setStatus(task.id, DownloadStatus.FAILED, e.message, now)
            return ProcessOutcome.StorageFull(e.message ?: "Storage full")
        }

        val relativePath = FileNames.relativePath(
            root = publisher.collectionRoot(kind),
            organization = card.profile.folderOrganization,
            profileName = card.profile.displayName,
            capturedAt = file.modifiedAt,
            importedAt = now,
            cameraFolder = file.remotePath.substringBeforeLast('/', "").substringAfterLast('/'),
        )
        val pending = try {
            publisher.createPending(file.filename, file.mimeType ?: FileKind.mimeTypeOf(file.filename), kind, relativePath, file.modifiedAt)
        } catch (e: IOException) {
            db.tasks().setStatus(task.id, DownloadStatus.FAILED, "Could not create local file: ${e.message}", now)
            return ProcessOutcome.FileFailed(e.message ?: "MediaStore error")
        }
        db.tasks().upsert(task.copy(status = DownloadStatus.DOWNLOADING, temporaryLocation = pending.uri.toString(),
            bytesDownloaded = 0, errorMessage = null, updatedAt = now))

        val meter = SpeedMeter()
        try {
            val result = publisher.openOutput(pending.uri).use { out ->
                CardDownloader.download(card.client, entry, out) { bytes, total ->
                    val speed = meter.update(bytes)
                    if (meter.shouldEmit()) _progress.value = TransferProgress(task.id, file.filename, bytes, total ?: file.sizeBytes, speed)
                }
            }
            db.tasks().setStatus(task.id, DownloadStatus.VERIFYING, null, System.currentTimeMillis())
            val published = publisher.publish(pending.uri)
            val capturedAt = if (kind == FileKind.JPEG) readCaptureTime(pending.uri) ?: file.modifiedAt else file.modifiedAt
            val existingImport = db.importedFiles().byIdentity(card.profile.id, file.remoteIdentity)
            val imported = ImportedFile(
                id = existingImport?.id ?: UUID.randomUUID().toString(),
                remoteFileId = file.id, cardProfileId = card.profile.id, remoteIdentity = file.remoteIdentity,
                originalFilename = file.filename, localUri = published.uri.toString(),
                relativePath = published.relativePath + published.displayName,
                mimeType = file.mimeType ?: FileKind.mimeTypeOf(file.filename),
                sizeBytes = result.bytes, sha256 = result.sha256, capturedAt = capturedAt,
                importedAt = System.currentTimeMillis(),
            )
            db.withTransaction {
                db.importedFiles().upsert(imported)
                db.tasks().upsert(task.copy(status = DownloadStatus.COMPLETED, bytesDownloaded = result.bytes,
                    totalBytes = result.bytes, temporaryLocation = null, errorMessage = null, updatedAt = System.currentTimeMillis()))
            }
            log.info(TAG, "Imported ${file.filename} (${result.bytes} B, ${"%.2f".format(meter.average() / 1_048_576)} MB/s)")
            return ProcessOutcome.Imported(imported, result.bytes)
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                publisher.delete(pending.uri)
                db.tasks().upsert(task.copy(status = DownloadStatus.INTERRUPTED, temporaryLocation = null,
                    bytesDownloaded = 0, errorMessage = "Stopped", updatedAt = System.currentTimeMillis()))
            }
            throw e
        } catch (e: VerificationException) {
            publisher.delete(pending.uri)
            val retries = task.retryCount + 1
            val giveUp = retries > maxRetries
            db.tasks().upsert(task.copy(
                status = if (giveUp) DownloadStatus.FAILED else DownloadStatus.QUEUED,
                retryCount = retries, temporaryLocation = null, bytesDownloaded = 0,
                errorMessage = e.message, updatedAt = System.currentTimeMillis(),
            ))
            log.warn(TAG, "${file.filename}: ${e.message} (attempt $retries)")
            if (!giveUp) delay(RETRY_DELAY_MS * retries) // the camera may still be writing it
            return ProcessOutcome.FileFailed(e.message ?: "Verification failed")
        } catch (e: CardHttpException) {
            publisher.delete(pending.uri)
            log.recordHttpStatus(e.code)
            val status = if (e.code == 404) DownloadStatus.FAILED else DownloadStatus.INTERRUPTED
            val msg = if (e.code == 404) "No longer on the card" else "Card returned HTTP ${e.code}"
            db.tasks().upsert(task.copy(status = status, temporaryLocation = null, bytesDownloaded = 0,
                errorMessage = msg, updatedAt = System.currentTimeMillis()))
            return if (e.code == 404) ProcessOutcome.FileFailed(msg) else ProcessOutcome.ConnectionError(e)
        } catch (e: InsufficientStorageException) {
            publisher.delete(pending.uri)
            db.tasks().setStatus(task.id, DownloadStatus.FAILED, e.message, System.currentTimeMillis())
            return ProcessOutcome.StorageFull(e.message ?: "Storage full")
        } catch (e: IOException) {
            publisher.delete(pending.uri)
            db.tasks().upsert(task.copy(status = DownloadStatus.INTERRUPTED, temporaryLocation = null,
                bytesDownloaded = 0, errorMessage = e.message ?: "Connection error", updatedAt = System.currentTimeMillis()))
            log.warn(TAG, "${file.filename}: transfer interrupted: ${e.message}")
            return ProcessOutcome.ConnectionError(e)
        } finally {
            _progress.value = null
        }
    }

    private fun readCaptureTime(uri: Uri): Long? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val exif = ExifInterface(input)
            val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: return@use null
            LocalDateTime.parse(raw, EXIF_DATE).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
    }.getOrNull()

    suspend fun cancel(taskId: String) {
        val t = db.tasks().get(taskId) ?: return
        if (t.status.isActive) return // the running transfer is stopped by pausing the queue
        db.tasks().setStatus(taskId, DownloadStatus.CANCELLED, "Cancelled", System.currentTimeMillis())
    }

    suspend fun retry(taskId: String) {
        val t = db.tasks().get(taskId) ?: return
        db.tasks().upsert(t.copy(status = DownloadStatus.QUEUED, retryCount = 0, errorMessage = null, updatedAt = System.currentTimeMillis()))
    }

    private class SpeedMeter {
        private val start = System.nanoTime()
        private var lastEmit = 0L
        private var windowStart = start
        private var windowBytes = 0L
        private var lastBytes = 0L
        private var rate = 0.0
        private var total = 0L

        fun update(bytes: Long): Double {
            val now = System.nanoTime()
            windowBytes += bytes - lastBytes
            lastBytes = bytes
            total = bytes
            val elapsed = (now - windowStart) / 1e9
            if (elapsed >= 1.0) {
                val instant = windowBytes / elapsed
                rate = if (rate == 0.0) instant else rate * 0.6 + instant * 0.4
                windowStart = now
                windowBytes = 0
            }
            return rate
        }

        fun shouldEmit(): Boolean {
            val now = System.nanoTime()
            if (now - lastEmit < 200_000_000L) return false
            lastEmit = now
            return true
        }

        fun average(): Double = total / ((System.nanoTime() - start) / 1e9).coerceAtLeast(0.001)
    }

    private companion object {
        const val TAG = "Transfer"
        const val RETRY_DELAY_MS = 3000L
        val EXIF_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
    }
}
