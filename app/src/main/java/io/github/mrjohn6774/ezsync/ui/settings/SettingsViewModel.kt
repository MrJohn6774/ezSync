package io.github.mrjohn6774.ezsync.ui.settings

import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.mrjohn6774.ezsync.AppContainer
import io.github.mrjohn6774.ezsync.core.database.CardProfile
import io.github.mrjohn6774.ezsync.core.diagnostics.DiagnosticsReport
import io.github.mrjohn6774.ezsync.core.network.CardConnectionManager
import io.github.mrjohn6774.ezsync.core.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class SettingsViewModel(val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val profiles: StateFlow<List<CardProfile>> = c.db.profiles().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val connection = c.connection.state
    val events = c.log.events
    val httpCounts = c.log.httpStatusCounts

    private val _firmwareSample = MutableStateFlow<String?>(null)
    val firmwareSample: StateFlow<String?> = _firmwareSample.asStateFlow()

    fun update(f: (AppSettings) -> AppSettings) = viewModelScope.launch { c.settings.update(f) }

    fun setActive(id: String) = update { it.copy(activeProfileId = id) }

    suspend fun loadProfile(id: String?): Pair<CardProfile, Boolean> {
        val existing = id?.let { c.db.profiles().get(it) }
        if (existing != null) return existing to c.credentials.hasPassword(existing.id)
        val s = c.settings.current()
        return CardProfile(
            id = UUID.randomUUID().toString(), displayName = "New camera", ssid = "", host = "192.168.4.1",
            syncMode = s.defaultSyncMode, createdAt = System.currentTimeMillis(),
        ) to false
    }

    /** [password] null = keep the stored one; empty = remove it. */
    fun saveProfile(profile: CardProfile, password: String?) = viewModelScope.launch {
        c.db.profiles().upsert(profile)
        if (password != null) c.credentials.setPassword(profile.id, password)
        if (c.settings.current().activeProfileId == null) c.settings.update { it.copy(activeProfileId = profile.id) }
    }

    fun deleteProfile(profile: CardProfile) = viewModelScope.launch {
        if (c.connection.activeCard.value?.profile?.id == profile.id) c.connection.disconnect()
        c.db.profiles().delete(profile)
        c.credentials.setPassword(profile.id, null)
        val remaining = c.db.profiles().count()
        if (c.settings.current().activeProfileId == profile.id) {
            c.settings.update { it.copy(activeProfileId = null) }
        }
        if (remaining == 0) c.settings.update { it.copy(activeProfileId = null) }
    }

    fun resetBaseline(profile: CardProfile) = viewModelScope.launch {
        c.db.baseline().clear(profile.id)
        c.db.profiles().upsert(profile.copy(initialPolicy = null, baselineAt = null))
    }

    /** Opt-in (spec 14): fetches anonymised structure samples of the card pages. */
    fun captureFirmwareSample() = viewModelScope.launch(Dispatchers.IO) {
        val card = c.connection.activeCard.value ?: run { _firmwareSample.value = "Not connected"; return@launch }
        val base = CardConnectionManager.baseUrlOf(card.profile) ?: return@launch
        _firmwareSample.value = DiagnosticsReport.captureFirmwareSample(card, base)
    }

    suspend fun exportIntent(): Intent = withContext(Dispatchers.IO) {
        val text = DiagnosticsReport.build(c.connection.state.value, c.connection.activeCard.value, c.log, _firmwareSample.value)
        val dir = File(c.app.filesDir, "diagnostics").apply { mkdirs() }
        val file = File(dir, "ezsync-diagnostics.txt").apply { writeText(text) }
        val uri = FileProvider.getUriForFile(c.app, "${c.app.packageName}.files", file)
        Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "ezSync diagnostics")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
