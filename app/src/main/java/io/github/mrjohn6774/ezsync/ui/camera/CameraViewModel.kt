package io.github.mrjohn6774.ezsync.ui.camera

import io.github.mrjohn6774.ezsync.core.sync.TransferProgress
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import io.github.mrjohn6774.ezsync.core.sync.AutoSyncStart
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.mrjohn6774.ezsync.AppContainer
import io.github.mrjohn6774.ezsync.core.database.CardProfile
import io.github.mrjohn6774.ezsync.core.database.ImportedWithSource
import io.github.mrjohn6774.ezsync.core.protocol.CardPaths
import io.github.mrjohn6774.ezsync.core.model.CardCapabilities
import io.github.mrjohn6774.ezsync.core.model.FileKind
import io.github.mrjohn6774.ezsync.core.model.InitialPolicy
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.model.SyncMode
import io.github.mrjohn6774.ezsync.core.network.ConnectionState
import io.github.mrjohn6774.ezsync.core.protocol.ThumbnailRotations
import io.github.mrjohn6774.ezsync.core.sync.EngineStatus
import io.github.mrjohn6774.ezsync.core.sync.RemoteIdentity
import io.github.mrjohn6774.ezsync.service.SyncService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

enum class TypeFilter(val label: String) {
    ALL("All"), JPEG("JPEG"), RAW("RAW"), VIDEO("Video"), NEW("Not imported"), IMPORTED("Imported")
}

enum class SortOrder(val label: String) {
    DATE_DESC("Newest first"), DATE_ASC("Oldest first"), NAME("Name"), SIZE("Largest first")
}

enum class RemoteStatus {
    NONE, QUEUED, IMPORTED,

    /** Imported earlier, then deleted from the phone. Auto-sync won't fetch it again; manual import can. */
    DELETED_LOCALLY,

    /** Imported, then deleted in the camera: only the phone has it now. Not a card file. */
    ON_PHONE_ONLY,
}

data class RemoteItem(
    val entry: RemoteEntry,
    val status: RemoteStatus,
    val thumbnailUrl: String?,
    /** For [RemoteStatus.ON_PHONE_ONLY]: the phone's copy, shown instead of a card thumbnail. */
    val localUri: String? = null,
    val localFileId: String? = null,
)

data class CameraUiState(
    val profile: CardProfile? = null,
    val connection: ConnectionState = ConnectionState.Disconnected,
    val engine: EngineStatus = EngineStatus(),
    val capabilities: CardCapabilities? = null,
    val path: String? = null,
    val items: List<RemoteItem> = emptyList(),
    val totalInFolder: Int = 0,
    val eligibleCount: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    val selection: Set<String> = emptySet(),
    val filter: TypeFilter = TypeFilter.ALL,
    val sort: SortOrder = SortOrder.DATE_DESC,
    /** Path of the card file shown full screen (not on the phone), or null. */
    val previewPath: String? = null,
    /** [previewPath] resolved against the unfiltered folder listing, with its live status. */
    val previewItem: RemoteItem? = null,
    val grid: Boolean = true,
    val askPolicy: Boolean = false,
    val message: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class CameraViewModel(private val c: AppContainer) : ViewModel() {
    private val path = MutableStateFlow<String?>(null)

    /** The card's files in [path]; null until that folder has been listed (so "missing" means deleted, not "not loaded"). */
    private data class Listed(val path: String?, val entries: List<RemoteEntry>)

    private val listing = MutableStateFlow(Listed(null, emptyList()))
    private val ui = MutableStateFlow(CameraUiState())

    private data class Known(val onPhone: Set<String>, val deleted: Set<String>, val open: Set<String>)

    private val identities = c.activeProfile.map { it?.id }.distinctUntilChanged().flatMapLatest { id ->
        if (id == null) flowOf(Known(emptySet(), emptySet(), emptySet()))
        else combine(
            c.db.importedFiles().observeIdentities(id),
            c.db.importedFiles().observeDeletedIdentities(id),
            c.db.tasks().observeOpenIdentities(id),
        ) { all, deleted, open -> deleted.toSet().let { d -> Known(all.toSet() - d, d, open.toSet()) } }
    }

    private val onPhone = c.activeProfile.map { it?.id }.distinctUntilChanged().flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else c.db.importedFiles().observeOnPhoneWithSource(id)
    }

    val state: StateFlow<CameraUiState> = combine(
        ui, listing, c.activeProfile, c.connection.state, c.engine.status,
    ) { u, listed, profile, conn, engine -> Snapshot(u, listed, profile, conn, engine) }
        .combine(identities) { s, known -> s to known }
        .combine(onPhone) { (s, known), phone -> build(s, known, phone) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CameraUiState())

    private data class Snapshot(val u: CameraUiState, val listed: Listed, val profile: CardProfile?, val conn: ConnectionState, val engine: EngineStatus) {
        val entries get() = listed.entries
    }

    private fun build(s: Snapshot, known: Known, phone: List<ImportedWithSource>): CameraUiState {
        val card = (s.conn as? ConnectionState.Connected)?.card
        val profileId = s.profile?.id
        fun statusOf(e: RemoteEntry): RemoteStatus {
            if (e.isDirectory || profileId == null) return RemoteStatus.NONE
            val id = RemoteIdentity.of(profileId, e)
            return when (id) {
                in known.onPhone -> RemoteStatus.IMPORTED
                in known.open -> RemoteStatus.QUEUED // includes a manual re-import of a deleted photo
                in known.deleted -> RemoteStatus.DELETED_LOCALLY
                else -> RemoteStatus.NONE
            }
        }
        val all = s.entries.map { RemoteItem(it, statusOf(it), if (it.kind == FileKind.JPEG) card?.client?.thumbnailUrl(it) else null) }
        // Only once this folder's listing is in: before that, every imported photo would look deleted.
        val phoneOnly = s.listed.path?.takeIf { card != null && it == path.value }
            ?.let { folder -> phoneOnlyItems(folder, s.entries, phone) }.orEmpty()
        val filtered = (all + phoneOnly).filter { item ->
            val e = item.entry
            e.isDirectory || when (s.u.filter) {
                TypeFilter.ALL -> e.kind != FileKind.OTHER
                TypeFilter.JPEG -> e.kind == FileKind.JPEG
                TypeFilter.RAW -> e.kind == FileKind.RAW
                TypeFilter.VIDEO -> e.kind == FileKind.VIDEO
                TypeFilter.NEW -> item.status != RemoteStatus.IMPORTED && item.status != RemoteStatus.ON_PHONE_ONLY && e.kind != FileKind.OTHER
                TypeFilter.IMPORTED -> item.status == RemoteStatus.IMPORTED || item.status == RemoteStatus.ON_PHONE_ONLY
            }
        }
        val sorted = filtered.sortedWith(
            compareBy<RemoteItem> { !it.entry.isDirectory }.then(
                when (s.u.sort) {
                    SortOrder.DATE_DESC -> compareByDescending<RemoteItem> { it.entry.modifiedAt ?: 0 }.thenByDescending { it.entry.name }
                    SortOrder.DATE_ASC -> compareBy<RemoteItem> { it.entry.modifiedAt ?: 0 }.thenBy { it.entry.name }
                    SortOrder.NAME -> compareBy { it.entry.name.lowercase() }
                    SortOrder.SIZE -> compareByDescending { it.entry.sizeBytes ?: 0 }
                },
            ),
        )
        val mode = s.profile?.syncMode?.takeIf { it != SyncMode.MANUAL } ?: SyncMode.JPEG_ONLY
        return s.u.copy(
            profile = s.profile, connection = s.conn, engine = s.engine, capabilities = card?.capabilities,
            path = path.value, items = sorted, totalInFolder = s.entries.count { !it.isDirectory },
            previewItem = s.u.previewPath?.let { p -> all.firstOrNull { it.entry.path == p } },
            eligibleCount = all.count { !it.entry.isDirectory && mode.accepts(it.entry.kind) && it.status == RemoteStatus.NONE },
        )
    }

    /** Orientation of card thumbnails, fetched per visible tile and remembered across sessions. */
    val rotations = ThumbnailRotations(
        client = { c.connection.activeCard.value?.client },
        store = ThumbnailRotations.FileStore(c.app.cacheDir.resolve("thumbnail-rotations.txt")),
    )

    init {
        viewModelScope.launch { rotations.restore() }
        // On (re)connection: open the newest camera folder and ask the first-connection question.
        viewModelScope.launch {
            // Take the card from the state itself, so "connected" and "which card" can't disagree.
            c.connection.state.map { (it as? ConnectionState.Connected)?.card }
                .distinctUntilChanged { a, b -> a === b }.collect { card ->
                if (card == null) return@collect
                if (card.profile.initialPolicy == null) ui.update { it.copy(askPolicy = true) }
                if (path.value == null) {
                    val newest = runCatching { card.client.listCameraFolders().maxByOrNull { it.path }?.path }
                        .onFailure { e -> if (e is CancellationException) throw e; c.log.warn("Browse", "Camera folders: ${e.javaClass.simpleName}: ${e.message}") }
                        .getOrNull()
                    path.value = newest ?: ""
                }
                load()
            }
        }
        // Refresh the folder after each automatic import so new captures show up.
        viewModelScope.launch {
            c.engine.imports.collect { load(quiet = true) }
        }
        // Auto-sync lists the card every poll: reuse those listings, so photos deleted in the
        // camera leave this page without extra requests to the card.
        viewModelScope.launch {
            c.engine.listings.collect { l ->
                val current = path.value?.takeIf { it.isNotEmpty() } ?: return@collect
                if (CardPaths.normalize(l.path) == CardPaths.normalize(current)) setListing(Listed(current, l.entries))
            }
        }
    }

    /** New contents for the current folder; files that left the card also leave the selection. */
    private fun setListing(l: Listed) {
        listing.value = l
        val paths = l.entries.mapTo(HashSet()) { it.path }
        ui.update { u -> if (u.selection.all { it in paths }) u else u.copy(selection = u.selection.filterTo(HashSet()) { it in paths }) }
    }

    fun load(quiet: Boolean = false) {
        val card = c.connection.activeCard.value ?: return
        viewModelScope.launch {
            if (!quiet) ui.update { it.copy(loading = true, error = null) }
            try {
                val requested = path.value
                val l = card.client.listDirectory(requested?.ifEmpty { null })
                c.cardContents.record(card.profile.id, requested.orEmpty(), l.entries)
                if (requested == path.value) setListing(Listed(requested, l.entries)) // ignore a reply for a folder we left
                c.log.info("Browse", "Listed '${l.path}': ${l.entries.size} entries")
                l.parseWarnings.forEach { c.log.warn("Parser", it) }
                ui.update { it.copy(loading = false, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                ui.update { it.copy(loading = false, error = "Couldn't read the card: ${e.message}") }
                c.connection.reportFailure("browse: ${e.message}")
            }
        }
    }

    fun open(entry: RemoteEntry) {
        if (!entry.isDirectory) return
        path.value = entry.path
        ui.update { it.copy(selection = emptySet()) }
        listing.value = Listed(null, emptyList())
        load()
    }

    fun navigateTo(p: String) {
        path.value = p
        ui.update { it.copy(selection = emptySet()) }
        listing.value = Listed(null, emptyList())
        load()
    }

    fun connect() = viewModelScope.launch {
        val profile = state.value.profile ?: return@launch
        path.value = null
        listing.value = Listed(null, emptyList())
        c.connection.connect(profile)
    }

    fun disconnect() {
        SyncService.stop(c.app)
        c.engine.stop()
        c.connection.disconnect()
        listing.value = Listed(null, emptyList())
        path.value = null
    }

    fun toggleSelect(entry: RemoteEntry) {
        // Only card files can be imported; photos deleted in the camera can't be selected.
        if (entry.isDirectory || listing.value.entries.none { it.path == entry.path }) return
        ui.update { u -> u.copy(selection = if (entry.path in u.selection) u.selection - entry.path else u.selection + entry.path) }
    }

    fun selectAllVisible() = ui.update { u ->
        u.copy(selection = state.value.items.filter { !it.entry.isDirectory && it.status != RemoteStatus.ON_PHONE_ONLY }.map { it.entry.path }.toSet())
    }
    fun clearSelection() = ui.update { it.copy(selection = emptySet()) }
    fun setFilter(f: TypeFilter) = ui.update { it.copy(filter = f) }
    fun setSort(s: SortOrder) = ui.update { it.copy(sort = s) }
    fun toggleGrid() = ui.update { it.copy(grid = !it.grid) }
    fun consumeMessage() = ui.update { it.copy(message = null) }

    /** Transfer progress, for the preview's Import button. */
    val progress: StateFlow<TransferProgress?> = c.processor.progress

    private val _openInGallery = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** Imported-file ids to show in the Gallery viewer. */
    val openInGallery: SharedFlow<String> = _openInGallery.asSharedFlow()

    /** Tap on a card file: photos on the phone open in the Gallery, anything else previews from the card. */
    fun tap(item: RemoteItem) {
        if (item.entry.isDirectory) return
        when {
            item.status == RemoteStatus.ON_PHONE_ONLY -> item.localFileId?.let { _openInGallery.tryEmit(it) }
            item.status == RemoteStatus.IMPORTED -> openInGallery(item.entry)
            else -> ui.update { it.copy(previewPath = item.entry.path) }
        }
    }

    fun closePreview() = ui.update { it.copy(previewPath = null) }

    fun importPreview() {
        val entry = state.value.previewItem?.entry ?: return
        enqueue(listOf(entry))
    }

    fun openInGallery(entry: RemoteEntry) = viewModelScope.launch {
        val profileId = state.value.profile?.id ?: return@launch
        val file = c.db.importedFiles().byIdentity(profileId, RemoteIdentity.of(profileId, entry))
        if (file == null || file.localDeleted) {
            ui.update { it.copy(message = "${entry.name} isn't on the phone") }
            return@launch
        }
        closePreview()
        _openInGallery.tryEmit(file.id)
    }

    fun importSelected() {
        val sel = state.value.selection
        enqueue(listing.value.entries.filter { it.path in sel })
        clearSelection()
    }

    fun importAllEligible() {
        val mode = state.value.profile?.syncMode?.takeIf { it != SyncMode.MANUAL } ?: SyncMode.JPEG_ONLY
        enqueue(state.value.items.filter { !it.entry.isDirectory && it.status == RemoteStatus.NONE && mode.accepts(it.entry.kind) }.map { it.entry })
    }

    private fun enqueue(entries: List<RemoteEntry>) = viewModelScope.launch {
        val profile = state.value.profile ?: return@launch
        val added = c.processor.enqueue(profile, entries, manual = true)
        ui.update { it.copy(message = if (added == 0) "Nothing new to import" else "Queued $added file(s)") }
        if (added > 0) {
            SyncService.start(c.app, auto = false)
            c.engine.nudge()
        }
    }

    fun startAutoSync() {
        val profile = state.value.profile ?: return
        if (profile.initialPolicy == null) {
            ui.update { it.copy(askPolicy = true) }
            return
        }
        viewModelScope.launch {
            val (_, note) = AutoSyncStart.prepare(c.db, profile)
            note?.let { n -> c.log.info("Sync", n); ui.update { it.copy(message = n) } }
            SyncService.start(c.app, auto = true)
        }
    }

    fun stopAutoSync() {
        SyncService.stop(c.app)
        c.engine.stop()
    }

    fun choosePolicy(policy: InitialPolicy?) = viewModelScope.launch {
        ui.update { it.copy(askPolicy = false) }
        if (policy == null) return@launch
        val profile = state.value.profile ?: return@launch
        val updated = profile.copy(
            initialPolicy = policy,
            syncMode = if (policy == InitialPolicy.BROWSE_ONLY) profile.syncMode else profile.syncMode.takeIf { it != SyncMode.MANUAL } ?: SyncMode.JPEG_ONLY,
            baselineAt = null,
        )
        c.db.baseline().clear(profile.id)
        c.db.profiles().upsert(updated)
        if (policy != InitialPolicy.BROWSE_ONLY) SyncService.start(c.app, auto = true)
    }
}
