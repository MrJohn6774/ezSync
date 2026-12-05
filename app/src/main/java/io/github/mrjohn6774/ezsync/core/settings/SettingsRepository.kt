package io.github.mrjohn6774.ezsync.core.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.mrjohn6774.ezsync.core.model.InitialPolicy
import io.github.mrjohn6774.ezsync.core.model.SyncMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

data class AppSettings(
    val activeProfileId: String? = null,
    val defaultSyncMode: SyncMode = SyncMode.JPEG_ONLY,
    val defaultInitialPolicy: InitialPolicy = InitialPolicy.NEW_ONLY,
    val pollIntervalSec: Int = 5,
    val settleDelaySec: Int = 2,
    val maxRetries: Int = 3,
    val keepScreenOn: Boolean = true,
    val autoShowNew: Boolean = true,
    val soundOnImport: Boolean = false,
    val notifyEachImport: Boolean = false,
    val thumbnailCacheMb: Int = 64,
    val queuePaused: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
) {
    companion object {
        val POLL_INTERVALS = listOf(3, 5, 10, 30, 60)
        val CACHE_SIZES_MB = listOf(32, 64, 128, 256)
    }
}

private val Context.dataStore by preferencesDataStore("settings")

class SettingsRepository(private val context: Context) {
    private object K {
        val activeProfile = stringPreferencesKey("active_profile")
        val syncMode = stringPreferencesKey("default_sync_mode")
        val initialPolicy = stringPreferencesKey("default_initial_policy")
        val poll = intPreferencesKey("poll_interval_sec")
        val settle = intPreferencesKey("settle_delay_sec")
        val retries = intPreferencesKey("max_retries")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val autoShow = booleanPreferencesKey("auto_show_new")
        val sound = booleanPreferencesKey("sound_on_import")
        val notifyEach = booleanPreferencesKey("notify_each_import")
        val thumbCache = intPreferencesKey("thumbnail_cache_mb")
        val paused = booleanPreferencesKey("queue_paused")
        val theme = stringPreferencesKey("theme")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p -> p.toSettings() }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val s = transform(p.toSettings())
            if (s.activeProfileId != null) p[K.activeProfile] = s.activeProfileId else p.remove(K.activeProfile)
            p[K.syncMode] = s.defaultSyncMode.name
            p[K.initialPolicy] = s.defaultInitialPolicy.name
            p[K.poll] = s.pollIntervalSec
            p[K.settle] = s.settleDelaySec
            p[K.retries] = s.maxRetries
            p[K.keepScreenOn] = s.keepScreenOn
            p[K.autoShow] = s.autoShowNew
            p[K.sound] = s.soundOnImport
            p[K.notifyEach] = s.notifyEachImport
            p[K.thumbCache] = s.thumbnailCacheMb
            p[K.paused] = s.queuePaused
            p[K.theme] = s.theme.name
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            activeProfileId = this[K.activeProfile],
            defaultSyncMode = enumOr(this[K.syncMode], d.defaultSyncMode),
            defaultInitialPolicy = enumOr(this[K.initialPolicy], d.defaultInitialPolicy),
            pollIntervalSec = this[K.poll] ?: d.pollIntervalSec,
            settleDelaySec = this[K.settle] ?: d.settleDelaySec,
            maxRetries = this[K.retries] ?: d.maxRetries,
            keepScreenOn = this[K.keepScreenOn] ?: d.keepScreenOn,
            autoShowNew = this[K.autoShow] ?: d.autoShowNew,
            soundOnImport = this[K.sound] ?: d.soundOnImport,
            notifyEachImport = this[K.notifyEach] ?: d.notifyEachImport,
            thumbnailCacheMb = this[K.thumbCache] ?: d.thumbnailCacheMb,
            queuePaused = this[K.paused] ?: d.queuePaused,
            theme = enumOr(this[K.theme], d.theme),
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default
}
