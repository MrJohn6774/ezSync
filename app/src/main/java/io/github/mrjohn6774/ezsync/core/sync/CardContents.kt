package io.github.mrjohn6774.ezsync.core.sync

import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.protocol.CardPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * What each card folder held when it was last listed (by auto-sync scans or the Camera page), so
 * screens can tell which imported photos were deleted in the camera. In memory only: a folder
 * that hasn't been listed since the app started is "unknown", never "deleted".
 */
class CardContents {
    /** Folder key ("profile|FOLDER") → normalised paths of the files listed in it. */
    private val _folders = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val folders: StateFlow<Map<String, Set<String>>> = _folders.asStateFlow()

    fun record(profileId: String, folder: String, entries: List<RemoteEntry>) {
        val files = entries.filterNot { it.isDirectory }.mapTo(HashSet()) { CardPaths.normalize(it.path) }
        _folders.update { it + (key(profileId, folder) to files) }
    }

    companion object {
        /** True only if [remotePath]'s folder was listed for [profileId] and the file wasn't in it. */
        fun isGone(folders: Map<String, Set<String>>, profileId: String, remotePath: String): Boolean {
            val path = CardPaths.normalize(remotePath)
            val listed = folders[key(profileId, path.substringBeforeLast('/', ""))] ?: return false
            return path !in listed
        }

        private fun key(profileId: String, folder: String) = "$profileId|${CardPaths.normalize(folder)}"
    }
}
