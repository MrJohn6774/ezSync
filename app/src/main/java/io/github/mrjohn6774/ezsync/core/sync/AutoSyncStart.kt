package io.github.mrjohn6774.ezsync.core.sync

import io.github.mrjohn6774.ezsync.core.database.AppDatabase
import io.github.mrjohn6774.ezsync.core.database.CardProfile
import io.github.mrjohn6774.ezsync.core.model.InitialPolicy
import io.github.mrjohn6774.ezsync.core.model.SyncMode

/**
 * Makes a profile able to auto-import before the user starts auto-sync.
 *
 * "Browse only" (FR-05 option 3) is a choice about photos already on the card, and "Manual" mode
 * means no automatic import at all. Starting auto-sync is an explicit request to import new
 * captures, so either setting would otherwise leave a session that silently imports nothing.
 * Existing photos stay protected: the profile switches to "Only new photos" with a fresh baseline,
 * taken on the session's first scan.
 */
object AutoSyncStart {

    /** Returns the profile to use and, if it was changed, a message explaining what changed. */
    suspend fun prepare(db: AppDatabase, profile: CardProfile): Pair<CardProfile, String?> {
        val needsPolicy = profile.initialPolicy == null || profile.initialPolicy == InitialPolicy.BROWSE_ONLY
        val needsMode = profile.syncMode == SyncMode.MANUAL
        if (!needsPolicy && !needsMode) return profile to null

        var updated = profile
        val notes = mutableListOf<String>()
        if (needsPolicy) {
            db.baseline().clear(profile.id)
            updated = updated.copy(initialPolicy = InitialPolicy.NEW_ONLY, baselineAt = null)
            if (profile.initialPolicy == InitialPolicy.BROWSE_ONLY) {
                notes += "Auto-sync imports photos taken from now on; photos already on the card stay there (import them manually)."
            }
        }
        if (needsMode) {
            updated = updated.copy(syncMode = SyncMode.JPEG_ONLY)
            notes += "Sync mode was Manual, switched to ${SyncMode.JPEG_ONLY.label}."
        }
        db.profiles().upsert(updated)
        return updated to notes.joinToString(" ").ifEmpty { null }
    }
}
