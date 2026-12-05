package io.github.mrjohn6774.ezsync.ui.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.mrjohn6774.ezsync.AppContainer
import io.github.mrjohn6774.ezsync.core.database.ImportedFile
import io.github.mrjohn6774.ezsync.core.model.InitialPolicy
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
    val connection: ConnectionState = ConnectionState.Disconnected,
    val engine: EngineStatus = EngineStatus(),
    val progress: TransferProgress? = null,
    val pending: Int = 0,
    val settings: AppSettings = AppSettings(),
    val profileName: String? = null,
)

class LiveViewModel(private val c: AppContainer) : ViewModel() {
    val state: StateFlow<LiveUiState> = combine(
        c.db.importedFiles().observeRecentJpegs(30),
        combine(c.connection.state, c.engine.status, c.processor.progress) { a, b, p -> Triple(a, b, p) },
        c.db.tasks().observePendingCount(),
        c.settings.settings,
        c.activeProfile,
    ) { recent, (conn, engine, progress), pending, settings, profile ->
        LiveUiState(recent, conn, engine, progress, pending, settings, profile?.displayName)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LiveUiState())

    val newImports: SharedFlow<ImportedFile> = c.engine.imports

    fun startSync() = viewModelScope.launch {
        val profile = c.activeProfile.first() ?: return@launch
        if (c.connection.state.value !is ConnectionState.Connected) c.connection.connect(profile)
        if (profile.initialPolicy == null) {
            // Live mode is for new captures: default to the safe "only new photos" policy.
            c.db.profiles().upsert(profile.copy(initialPolicy = InitialPolicy.NEW_ONLY))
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
