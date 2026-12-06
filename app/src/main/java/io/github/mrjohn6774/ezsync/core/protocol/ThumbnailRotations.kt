package io.github.mrjohn6774.ezsync.core.protocol

import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.storage.JpegOrientation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okio.Buffer
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Rotation (clockwise degrees) for card thumbnails. The card's EXIF thumbnail has no orientation
 * of its own, so it is read from the first bytes of the full JPEG with a Range request.
 *
 * Each read costs about a second on the LZ1801 (the card opens the file before sending any
 * data), so results are kept in memory and in [store], and a photo is only read once. Reads run
 * [parallel] at a time (default 1: the card client allows two requests, and the other one is kept
 * for thumbnails and listings); a caller cancelled while waiting costs nothing. Network failures
 * are not remembered, so a retry after reconnecting can still succeed.
 */
class ThumbnailRotations(
    private val store: Store = Store.None,
    parallel: Int = 1,
    private val client: () -> CardClient?,
) {
    private val cache = ConcurrentHashMap<String, Int>()
    private val gate = Semaphore(parallel)
    private val restoreLock = Mutex()
    @Volatile private var restored = false

    /** Rotation already known for [entry], or null if it has to be fetched. */
    fun known(entry: RemoteEntry): Int? = cache[key(entry)]

    /** Loads remembered rotations (once); [load] waits for it, so call it early to warm up. */
    suspend fun restore() {
        if (restored) return
        restoreLock.withLock {
            if (restored) return
            withContext(Dispatchers.IO) { store.loadAll() }.forEach { (k, v) -> cache.putIfAbsent(k, v) }
            restored = true
        }
    }

    /** Rotation for [entry]; 0 when it can't be determined. */
    suspend fun load(entry: RemoteEntry): Int {
        restore()
        known(entry)?.let { return it }
        return gate.withPermit {
            known(entry)?.let { return@withPermit it }
            val card = client() ?: return@withPermit 0
            val degrees = try {
                JpegOrientation.degrees(read(card, entry))
            } catch (e: CardHttpException) {
                0 // the card answered: treat as unrotated and remember it
            } catch (e: IOException) {
                return@withPermit 0 // link trouble: don't remember, try again next time
            }
            val k = key(entry)
            cache[k] = degrees
            withContext(Dispatchers.IO) { store.save(k, degrees) }
            degrees
        }
    }

    private fun key(e: RemoteEntry) = "${e.url}|${e.sizeBytes}|${e.modifiedAt}"

    /** Where rotations survive between sessions. */
    interface Store {
        fun loadAll(): Map<String, Int>
        fun save(key: String, degrees: Int)

        object None : Store {
            override fun loadAll() = emptyMap<String, Int>()
            override fun save(key: String, degrees: Int) = Unit
        }
    }

    /** Append-only "key<TAB>degrees" lines, meant for the app's cache folder (Android may clear it). */
    class FileStore(private val file: File, private val maxBytes: Long = 1L shl 20) : Store {
        override fun loadAll(): Map<String, Int> {
            if (!file.exists()) return emptyMap()
            if (file.length() > maxBytes) { file.delete(); return emptyMap() } // start over rather than grow forever
            return runCatching {
                file.readLines().mapNotNull { line ->
                    val tab = line.lastIndexOf('\t')
                    val degrees = line.substring(tab + 1).toIntOrNull()
                    if (tab <= 0 || degrees == null || degrees !in VALID) null else line.substring(0, tab) to degrees
                }.toMap()
            }.getOrDefault(emptyMap())
        }

        @Synchronized
        override fun save(key: String, degrees: Int) {
            if ('\n' in key || '\r' in key || '\t' in key || degrees !in VALID) return
            runCatching { file.parentFile?.mkdirs(); file.appendText("$key\t$degrees\n") }
        }

        private companion object { val VALID = setOf(0, 90, 180, 270) }
    }

    companion object {
        /**
         * EXIF orientation of [entry], read from at most [JpegOrientation.PREFIX_BYTES] of the file
         * and stopping as soon as the tag is found (it is normally in the first TCP segment).
         */
        suspend fun read(client: CardClient, entry: RemoteEntry): Int? = withContext(Dispatchers.IO) {
            val limit = JpegOrientation.PREFIX_BYTES.toLong()
            client.download(entry, rangeStart = 0, rangeEnd = limit - 1).use { response ->
                // Both a 206 and a full 200 start at byte 0; stop reading at the limit either way.
                val source = response.body.source()
                val buffer = Buffer()
                var found: Int? = null
                while (found == null && buffer.size < limit && source.read(buffer, limit - buffer.size) != -1L) {
                    found = JpegOrientation.parse(buffer.copy().readByteArray())
                }
                found
            }
        }
    }
}
