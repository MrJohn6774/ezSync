package io.github.mrjohn6774.ezsync.core.sync

import io.github.mrjohn6774.ezsync.core.model.InitialPolicy
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.model.SyncMode
import io.github.mrjohn6774.ezsync.core.protocol.CardPaths

/**
 * Tracks whether remote files have stopped changing (spec 7.2). A file is stable once it was
 * listed with the same size and timestamp on two consecutive scans of its folder, and has been
 * visible for at least [settleMs].
 */
class StabilityTracker(private val settleMs: Long) {
    private data class Observation(val size: Long?, val modifiedAt: Long?, val firstSeenAt: Long, val sightings: Int)

    private val observations = HashMap<String, Observation>()

    /** Records a scan of [folders]. Entries no longer listed in those folders are forgotten. */
    fun observe(folders: Collection<String>, entries: List<RemoteEntry>, now: Long) {
        val folderKeys = folders.map { CardPaths.normalize(it) }.toSet()
        val listed = HashSet<String>()
        for (e in entries) {
            val key = CardPaths.normalize(e.path)
            listed += key
            val prev = observations[key]
            observations[key] = if (prev != null && prev.size == e.sizeBytes && prev.modifiedAt == e.modifiedAt) {
                prev.copy(sightings = prev.sightings + 1)
            } else {
                Observation(e.sizeBytes, e.modifiedAt, now, 1)
            }
        }
        observations.keys.removeAll { key -> key.substringBeforeLast('/', "") in folderKeys && key !in listed }
    }

    fun isStable(entry: RemoteEntry, now: Long): Boolean {
        val o = observations[CardPaths.normalize(entry.path)] ?: return false
        if (o.size == 0L) return false // FAT entry created but not yet written
        return o.sightings >= 2 && now - o.firstSeenAt >= settleMs
    }

    fun isTracked(entry: RemoteEntry) = observations.containsKey(CardPaths.normalize(entry.path))

    fun clear() = observations.clear()
}

/** Pure decision logic for what to queue (spec 7.3 steps 4–8). */
object SyncPlanner {
    data class Plan(val toEnqueue: List<RemoteEntry>, val waitingForStability: List<RemoteEntry>)

    fun plan(
        profileId: String,
        entries: List<RemoteEntry>,
        mode: SyncMode,
        policy: InitialPolicy,
        baseline: Set<String>,
        imported: Set<String>,
        open: Set<String>,
        isStable: (RemoteEntry) -> Boolean,
    ): Plan {
        if (mode == SyncMode.MANUAL || policy == InitialPolicy.BROWSE_ONLY) return Plan(emptyList(), emptyList())
        val enqueue = mutableListOf<RemoteEntry>()
        val waiting = mutableListOf<RemoteEntry>()
        for (e in entries) {
            if (e.isDirectory || !mode.accepts(e.kind)) continue
            val id = RemoteIdentity.of(profileId, e)
            if (id in imported || id in open) continue
            if (policy == InitialPolicy.NEW_ONLY && id in baseline) continue
            if (isStable(e)) enqueue += e else waiting += e
        }
        // Oldest first so captures arrive in shooting order.
        return Plan(enqueue.sortedWith(compareBy({ it.modifiedAt ?: Long.MAX_VALUE }, { it.path })), waiting)
    }
}
