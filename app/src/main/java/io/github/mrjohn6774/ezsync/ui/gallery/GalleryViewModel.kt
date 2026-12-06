package io.github.mrjohn6774.ezsync.ui.gallery

import androidx.core.net.toUri
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.mrjohn6774.ezsync.AppContainer
import io.github.mrjohn6774.ezsync.core.database.CardProfile
import io.github.mrjohn6774.ezsync.core.database.ImportedFile
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.network.ConnectionState
import io.github.mrjohn6774.ezsync.service.SyncService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class GroupBy(val label: String) { DATE("Date"), CAMERA("Camera") }

data class GalleryGroup(val title: String, val files: List<ImportedFile>)

data class GalleryUiState(
    val all: List<ImportedFile> = emptyList(),
    val groups: List<GalleryGroup> = emptyList(),
    val profiles: List<CardProfile> = emptyList(),
    val cameraFilter: String? = null,
    val groupBy: GroupBy = GroupBy.DATE,
    val cardConnected: Boolean = false,
    val message: String? = null,
    /** False until the database has delivered the first list (an empty list then means "no photos"). */
    val loaded: Boolean = false,
)

class GalleryViewModel(private val c: AppContainer) : ViewModel() {
    private val filter = MutableStateFlow<String?>(null)
    private val groupBy = MutableStateFlow(GroupBy.DATE)
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<GalleryUiState> = combine(
        c.db.importedFiles().observeAll(), c.db.profiles().observeAll(), filter, groupBy,
        combine(c.connection.state, message) { a, b -> a to b },
    ) { files, profiles, cam, g, (conn, msg) ->
        val visible = files.filter { cam == null || it.cardProfileId == cam }
        val names = profiles.associate { it.id to it.displayName }
        val groups = when (g) {
            GroupBy.DATE -> visible.groupBy { dateOf(it) }.toSortedMap(compareByDescending { it })
                .map { (d, list) -> GalleryGroup(io.github.mrjohn6774.ezsync.ui.common.Format.date(d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()), list) }
            GroupBy.CAMERA -> visible.groupBy { names[it.cardProfileId] ?: "Unknown camera" }.map { (n, l) -> GalleryGroup(n, l) }
        }
        GalleryUiState(visible, groups, profiles, cam, g, conn is ConnectionState.Connected, msg, loaded = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GalleryUiState())

    private fun dateOf(f: ImportedFile): LocalDate =
        Instant.ofEpochMilli(f.capturedAt ?: f.importedAt).atZone(ZoneId.systemDefault()).toLocalDate()

    fun setCameraFilter(id: String?) { filter.value = id }
    fun setGroupBy(g: GroupBy) { groupBy.value = g }
    fun consumeMessage() { message.value = null }

    suspend fun exists(file: ImportedFile): Boolean = withContext(Dispatchers.IO) { c.publisher.exists(file.localUri.toUri()) }

    /**
     * Deletes the local copy only (FR-09); the card is never touched. Returns false when Android
     * requires user confirmation (file no longer owned by this install), handled by the caller.
     */
    suspend fun deleteLocal(file: ImportedFile): Boolean = withContext(Dispatchers.IO) {
        try {
            c.app.contentResolver.delete(file.localUri.toUri(), null, null)
            c.db.importedFiles().markLocalDeleted(file.id)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun markDeleted(file: ImportedFile) = viewModelScope.launch { c.db.importedFiles().markLocalDeleted(file.id) }

    /** Re-download a missing local file from the connected card. */
    fun redownload(file: ImportedFile) = viewModelScope.launch {
        val card = c.connection.activeCard.value
        val remote = file.remoteFileId?.let { c.db.remoteFiles().get(it) }
        if (card == null || remote == null || card.profile.id != file.cardProfileId) {
            message.update { "Connect to the card this photo came from first" }
            return@launch
        }
        val entry = RemoteEntry(remote.remotePath, remote.filename, false, remote.downloadUrl, remote.thumbnailUrl,
            remote.sizeBytes, remote.sizeExact, remote.modifiedAt)
        c.db.importedFiles().markLocalDeleted(file.id)
        val added = c.processor.enqueue(card.profile, listOf(entry), manual = true)
        message.update { if (added > 0) "Re-downloading ${file.originalFilename}" else "Already queued" }
        if (added > 0) SyncService.start(c.app, auto = false)
    }
}
