package io.github.mrjohn6774.ezsync.core.sync

import io.github.mrjohn6774.ezsync.core.database.AppDatabase
import io.github.mrjohn6774.ezsync.core.database.BaselineEntry
import io.github.mrjohn6774.ezsync.core.database.CardProfile
import io.github.mrjohn6774.ezsync.core.database.ImportedFile
import io.github.mrjohn6774.ezsync.core.database.SyncSession
import io.github.mrjohn6774.ezsync.core.diagnostics.DiagnosticsLog
import io.github.mrjohn6774.ezsync.core.model.InitialPolicy
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.network.ActiveCard
import io.github.mrjohn6774.ezsync.core.network.CardConnectionManager
import io.github.mrjohn6774.ezsync.core.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

enum class EnginePhase(val label: String) {
    IDLE("Idle"),
    WAITING_FOR_CARD("Waiting for card"),
    SCANNING("Scanning card"),
    DOWNLOADING("Downloading"),
    WATCHING("Watching for new photos"),
    PAUSED("Queue paused"),
}

/** A folder as the engine just listed it (files and subfolders). */
data class FolderListing(val profileId: String, val path: String, val entries: List<RemoteEntry>)

data class EngineStatus(
    val running: Boolean = false,
    val autoSync: Boolean = false,
    val phase: EnginePhase = EnginePhase.IDLE,
    val profileId: String? = null,
    val sessionStartedAt: Long? = null,
    val importedThisSession: Int = 0,
    val failedThisSession: Int = 0,
    val bytesThisSession: Long = 0,
    val waitingForStability: Int = 0,
    val lastScanAt: Long? = null,
    val lastImported: ImportedFile? = null,
    val lastError: String? = null,
)

/**
 * The synchronisation loop (spec 7.3). Runs inside [io.github.mrjohn6774.ezsync.service.SyncService].
 * Scans and downloads are strictly sequential, so the card never sees overlapping requests
 * from the engine. A failed scan is never treated as an empty card, and files that vanish from
 * the card never cause local deletions.
 */
class SyncEngine(
    private val connection: CardConnectionManager,
    private val processor: TransferProcessor,
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val log: DiagnosticsLog,
    private val scope: CoroutineScope,
) {
    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _imports = MutableSharedFlow<ImportedFile>(extraBufferCapacity = 16)
    /** Emits each successfully imported file. */
    val imports: SharedFlow<ImportedFile> = _imports.asSharedFlow()

    private val _listings = MutableSharedFlow<FolderListing>(extraBufferCapacity = 16)
    /** Each folder listing taken by a scan, so screens can show the card's current contents without asking it again. */
    val listings: SharedFlow<FolderListing> = _listings.asSharedFlow()

    private var job: Job? = null
    @Volatile private var autoSync = false
    private val wake = MutableStateFlow(0L)

    /** Starts (or reconfigures) the session. [auto] = scan for new files; false = only drain the queue. */
    fun start(profile: CardProfile, auto: Boolean) {
        autoSync = auto || autoSync && job?.isActive == true
        _status.update { it.copy(autoSync = autoSync) }
        if (job?.isActive == true && _status.value.profileId == profile.id) {
            nudge()
            return
        }
        job?.cancel()
        job = scope.launch(Dispatchers.IO) { runSession(profile) }
    }

    /** Switches automatic scanning off but lets the session finish its queue. */
    fun setAutoSync(enabled: Boolean) {
        autoSync = enabled
        _status.update { it.copy(autoSync = enabled) }
        nudge()
    }

    fun stop() {
        job?.cancel()
        job = null
        autoSync = false
    }

    /** Wakes the loop early (new manual task, queue resumed). */
    fun nudge() = wake.update { it + 1 }

    private suspend fun runSession(initialProfile: CardProfile) {
        var profile = initialProfile
        val sessionId = UUID.randomUUID().toString()
        val startedAt = System.currentTimeMillis()
        val policy = profile.initialPolicy ?: InitialPolicy.NEW_ONLY
        db.sessions().insert(SyncSession(sessionId, profile.id, startedAt, null, profile.syncMode, policy))
        _status.value = EngineStatus(running = true, autoSync = autoSync, profileId = profile.id, sessionStartedAt = startedAt)
        log.info(TAG, "Session started (${profile.syncMode.label}, auto=$autoSync)")

        val tracker = StabilityTracker(settings.current().settleDelaySec * 1000L)
        var cycle = 0
        var nextScanAt = 0L
        var knownFolders = emptySet<String>()
        try {
            while (currentCoroutineContext().isActive) {
                setPhase(EnginePhase.WAITING_FOR_CARD)
                val card = connection.awaitConnected()
                if (card.profile.id != profile.id) break // user switched cards
                profile = db.profiles().get(profile.id) ?: break
                val cfg = settings.current()
                val now = System.currentTimeMillis()

                if (autoSync && now >= nextScanAt) {
                    setPhase(EnginePhase.SCANNING)
                    try {
                        knownFolders = scan(card, profile, tracker, cycle, knownFolders)
                        cycle++
                        _status.update { it.copy(lastScanAt = System.currentTimeMillis(), lastError = null) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: IOException) {
                        log.warn(TAG, "Scan failed: ${e.message}")
                        _status.update { it.copy(lastError = "Scan failed: ${e.message}") }
                        connection.reportFailure("scan: ${e.message}")
                        delay(FAILURE_PAUSE_MS)
                        continue
                    }
                    nextScanAt = System.currentTimeMillis() + cfg.pollIntervalSec * 1000L
                }

                if (cfg.queuePaused) {
                    setPhase(EnginePhase.PAUSED)
                    waitUntil(if (autoSync) nextScanAt else Long.MAX_VALUE)
                    continue
                }

                setPhase(EnginePhase.DOWNLOADING)
                when (val outcome = processor.processNext(card, cfg.maxRetries)) {
                    ProcessOutcome.NoWork -> {
                        if (!autoSync) break
                        setPhase(EnginePhase.WATCHING)
                        waitUntil(nextScanAt)
                    }
                    is ProcessOutcome.Imported -> {
                        _status.update {
                            it.copy(importedThisSession = it.importedThisSession + 1,
                                bytesThisSession = it.bytesThisSession + outcome.bytes, lastImported = outcome.file)
                        }
                        _imports.tryEmit(outcome.file)
                    }
                    is ProcessOutcome.FileFailed -> _status.update {
                        it.copy(failedThisSession = it.failedThisSession + 1, lastError = outcome.message)
                    }
                    is ProcessOutcome.ConnectionError -> {
                        _status.update { it.copy(lastError = outcome.error.message) }
                        connection.reportFailure("download: ${outcome.error.message}")
                        delay(FAILURE_PAUSE_MS)
                    }
                    is ProcessOutcome.StorageFull -> {
                        log.error(TAG, outcome.message)
                        _status.update { it.copy(lastError = outcome.message) }
                        settings.update { it.copy(queuePaused = true) }
                    }
                }
            }
        } finally {
            withContext(NonCancellable) {
                val s = _status.value
                db.sessions().upsert(SyncSession(sessionId, profile.id, startedAt, System.currentTimeMillis(),
                    profile.syncMode, policy, s.importedThisSession, s.failedThisSession, s.bytesThisSession))
                log.info(TAG, "Session ended: ${s.importedThisSession} imported, ${s.failedThisSession} failed")
                _status.update { it.copy(running = false, phase = EnginePhase.IDLE, autoSync = false) }
            }
        }
    }

    /**
     * Lists camera folders (all of them periodically or when a new folder appears; otherwise the
     * newest folder plus folders with files still settling), updates stability and queues files.
     * Returns the set of known folder paths.
     */
    private suspend fun scan(
        card: ActiveCard,
        profile: CardProfile,
        tracker: StabilityTracker,
        cycle: Int,
        knownFolders: Set<String>,
    ): Set<String> {
        val folders = card.client.listCameraFolders().map { it.path }.sorted()
        val newFolder = folders.any { it !in knownFolders }
        val full = cycle % FULL_RESCAN_EVERY == 0 || newFolder || profile.baselineAt == null
        val toList = if (full) folders else {
            val settling = status.value.waitingForStability
            val newest = folders.lastOrNull()
            // Folders of files that are still being watched for stability.
            buildSet {
                newest?.let(::add)
                if (settling > 0) addAll(lastWaitingFolders)
            }.toList()
        }

        val entries = mutableListOf<RemoteEntry>()
        for (folder in toList) {
            val listing = card.client.listDirectory(folder)
            listing.parseWarnings.forEach { log.warn("Parser", "$folder: $it") }
            _listings.tryEmit(FolderListing(profile.id, folder, listing.entries))
            entries += listing.entries.filterNot { it.isDirectory }
        }
        val now = System.currentTimeMillis()
        tracker.observe(toList, entries, now)

        var current = profile
        if (full && profile.initialPolicy == InitialPolicy.NEW_ONLY && profile.baselineAt == null) {
            // Spec FR-05: snapshot what is on the card before any automatic import starts.
            db.baseline().insertAll(entries.map {
                BaselineEntry(profile.id, RemoteIdentity.of(profile.id, it), it.path, now)
            })
            current = profile.copy(baselineAt = now)
            db.profiles().upsert(current)
            log.info(TAG, "Baseline: ${entries.size} existing files will not be auto-imported")
        }

        val plan = SyncPlanner.plan(
            profileId = profile.id,
            entries = entries,
            mode = current.syncMode,
            policy = current.initialPolicy ?: InitialPolicy.NEW_ONLY,
            baseline = db.baseline().identities(profile.id).toHashSet(),
            imported = db.importedFiles().identities(profile.id).toHashSet(),
            open = db.tasks().observeOpenIdentities(profile.id).first().toHashSet(),
            isStable = { tracker.isStable(it, now) },
        )
        lastWaitingFolders = plan.waitingForStability.map { it.parentPath }.toSet()
        if (plan.toEnqueue.isNotEmpty()) {
            val added = processor.enqueue(current, plan.toEnqueue, manual = false)
            if (added > 0) log.info(TAG, "Queued $added new file(s)")
        }
        _status.update { it.copy(waitingForStability = plan.waitingForStability.size) }
        return folders.toSet()
    }

    @Volatile private var lastWaitingFolders: Set<String> = emptySet()

    private fun setPhase(p: EnginePhase) = _status.update { it.copy(phase = p) }

    private suspend fun waitUntil(deadline: Long) {
        val start = wake.value
        val ms = (deadline - System.currentTimeMillis()).coerceAtLeast(0)
        withTimeoutOrNull(if (deadline == Long.MAX_VALUE) Long.MAX_VALUE else ms) {
            wake.first { it != start }
        }
    }

    private companion object {
        const val TAG = "Sync"
        const val FULL_RESCAN_EVERY = 12
        const val FAILURE_PAUSE_MS = 2000L
    }
}
