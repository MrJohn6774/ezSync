package io.github.mrjohn6774.ezsync.core.sync

import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.protocol.CardPaths

/**
 * Identity of a remote file (spec 7.1): profile + normalised path + listed size + listed
 * timestamp. Filenames alone are not unique: cameras reuse them after formatting or counter
 * rollover, and the size/timestamp then differ.
 *
 * Uses the values *as listed* (e.g. KB-rounded) so that consecutive scans agree.
 */
object RemoteIdentity {
    fun of(profileId: String, entry: RemoteEntry): String =
        of(profileId, entry.path, entry.sizeBytes, entry.modifiedAt)

    fun of(profileId: String, path: String, sizeBytes: Long?, modifiedAt: Long?): String =
        listOf(profileId, CardPaths.normalize(path), sizeBytes?.toString() ?: "?", modifiedAt?.toString() ?: "?")
            .joinToString("|")
}
