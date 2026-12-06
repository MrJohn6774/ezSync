package io.github.mrjohn6774.ezsync

import android.app.Application
import io.github.mrjohn6774.ezsync.core.database.AppDatabase
import io.github.mrjohn6774.ezsync.core.database.CardProfile
import io.github.mrjohn6774.ezsync.core.diagnostics.DiagnosticsLog
import io.github.mrjohn6774.ezsync.core.network.CardConnectionManager
import io.github.mrjohn6774.ezsync.core.network.CardNetworkManager
import io.github.mrjohn6774.ezsync.core.settings.CredentialStore
import io.github.mrjohn6774.ezsync.core.settings.SettingsRepository
import io.github.mrjohn6774.ezsync.core.storage.MediaStorePublisher
import io.github.mrjohn6774.ezsync.core.sync.CardContents
import io.github.mrjohn6774.ezsync.core.sync.SyncEngine
import io.github.mrjohn6774.ezsync.core.sync.TransferProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID

/** Hand-written dependency container; one per process. */
class AppContainer(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = AppDatabase.create(app)
    val settings = SettingsRepository(app)
    val credentials = CredentialStore(app)
    val log = DiagnosticsLog()
    val networks = CardNetworkManager(app)
    val connection = CardConnectionManager(networks, credentials, db.profiles(), log, scope)
    val publisher = MediaStorePublisher(app)
    val processor = TransferProcessor(app, db, publisher, log)
    val engine = SyncEngine(connection, processor, db, settings, log, scope)
    val cardContents = CardContents()

    /** The selected profile (falls back to the first one). */
    val activeProfile: Flow<CardProfile?> =
        combine(settings.settings, db.profiles().observeAll()) { s, all ->
            all.firstOrNull { it.id == s.activeProfileId } ?: all.firstOrNull()
        }

    init {
        scope.launch { engine.listings.collect { cardContents.record(it.profileId, it.path, it.entries) } }
        scope.launch(Dispatchers.IO) {
            processor.recoverInterrupted()
            db.sessions().closeOpenSessions(System.currentTimeMillis())
            ensureDefaultProfile()
        }
    }

    private suspend fun ensureDefaultProfile() {
        if (db.profiles().count() > 0) return
        val s = settings.current()
        val profile = CardProfile(
            id = UUID.randomUUID().toString(),
            displayName = DefaultCard.NAME,
            ssid = DefaultCard.SSID,
            host = DefaultCard.HOST,
            port = DefaultCard.PORT,
            syncMode = s.defaultSyncMode,
            createdAt = System.currentTimeMillis(),
        )
        db.profiles().upsert(profile)
        credentials.setPassword(profile.id, DefaultCard.PASSWORD)
        settings.update { it.copy(activeProfileId = profile.id) }
    }
}

/** Defaults from SPEC.md FR-01. All are editable in Settings › Card profiles. */
object DefaultCard {
    const val NAME = "Nikon D810"
    const val SSID = "NIKON_D810"
    const val PASSWORD = "77743952"
    const val HOST = "192.168.4.1"
    const val PORT = 80
}
