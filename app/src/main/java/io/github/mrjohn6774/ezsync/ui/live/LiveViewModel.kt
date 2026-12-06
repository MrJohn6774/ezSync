package io.github.mrjohn6774.ezsync.ui.live

import android.widget.Toast
import io.github.mrjohn6774.ezsync.core.sync.AutoSyncStart
import io.github.mrjohn6774.ezsync.core.sync.CardContents
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.mrjohn6774.ezsync.AppContainer
import io.github.mrjohn6774.ezsync.core.database.ImportedFile
import io.github.mrjohn6774.ezsync.core.network.ConnectionState
import io.github.mrjohn6774.ezsync.core.settings.AppSettings
import io.github.mrjohn6774.ezsync.core.sync.EngineStatus
import io.github.mrjohn6774.ezsync.core.sync.TransferProgress
import io.github.mrjohn6774.ezsync.service.SyncService
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LiveUiState(
    val recent: List<ImportedFile> = emptyList(),
    /** Ids of [recent] photos deleted in the camera: only the phone has them. */
    val phoneOnly: Set<String> = emptySet(),
    val connection: ConnectionState = ConnectionState.Disconnected,
    val engine: EngineStatus = EngineStatus(),
    val progress: TransferProgress? = null,
    val pending: Int = 0,
    val settings: AppSettings = AppSettings(),
    val profileName: String? = null,
)

class LiveViewModel(private val c: AppContainer) : ViewModel() {
    private val recent = combine(c.db.importedFiles().observeRecentJpegs(30), c.cardContents.folders) { rows, folders ->
        rows.map { it.file } to rows.filter { r ->
            r.remotePath != null && CardContents.isGone(folders, r.file.cardProfileId, r.remotePath)
        }.mapTo(HashSet()) { it.file.id }
    }

    val state: StateFlow<LiveUiState> = combine(
        recent,
        combine(c.connection.state, c.engine.status, c.processor.progress) { a, b, p -> Triple(a, b, p) },
        c.db.tasks().observePendingCount(),
        c.settings.settings,
        c.activeProfile,
    ) { (files, phoneOnly), (conn, engine, progress), pending, settings, profile ->
        LiveUiState(files, phoneOnly, conn, engine, progress, pending, settings, profile?.displayName)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LiveUiState())

    val newImports: SharedFlow<ImportedFile> = c.engine.imports

    fun startSync() = viewModelScope.launch {
        val profile = c.activeProfile.first() ?: return@launch
        if (c.connection.state.value !is ConnectionState.Connected) c.connection.connect(profile)
        // Live mode is for new captures: no choice yet, "Browse only" or Manual mode all become
        // "only new photos" so the session actually imports what is shot next.
        val (_, note) = AutoSyncStart.prepare(c.db, profile)
        note?.let {
            c.log.info("Sync", it)
            Toast.makeText(c.app, it, Toast.LENGTH_LONG).show()
        }
        SyncService.start(c.app, auto = true)
    }

    fun stopSync() {
        SyncService.stop(c.app)
        c.engine.stop()
    }

    fun setKeepScreenOn(v: Boolean) = update { it.copy(keepScreenOn = v) }
    fun setAutoShow(v: Boolean) = update { it.copy(autoShowNew = v) }
    fun setSound(v: Boolean) = update { it.copy(soundOnImport = v) }

    private fun update(f: (AppSettings) -> AppSettings) = viewModelScope.launch { c.settings.update(f) }
}
