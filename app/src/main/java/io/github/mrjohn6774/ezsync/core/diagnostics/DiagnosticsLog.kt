package io.github.mrjohn6774.ezsync.core.diagnostics

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-memory ring buffer of connection, protocol and transfer events for the diagnostics screen.
 * Never pass passwords or image bytes here.
 */
class DiagnosticsLog(private val capacity: Int = 300) {
    enum class Level { INFO, WARN, ERROR }

    data class Event(val at: Long, val level: Level, val tag: String, val message: String)

    private val _events = MutableStateFlow<List<Event>>(emptyList())
    val events: StateFlow<List<Event>> = _events.asStateFlow()

    private val _httpStatus = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val httpStatusCounts: StateFlow<Map<Int, Int>> = _httpStatus.asStateFlow()

    fun info(tag: String, message: String) = add(Level.INFO, tag, message)
    fun warn(tag: String, message: String) = add(Level.WARN, tag, message)
    fun error(tag: String, message: String) = add(Level.ERROR, tag, message)

    fun recordHttpStatus(code: Int) = _httpStatus.update { it + (code to ((it[code] ?: 0) + 1)) }

    private fun add(level: Level, tag: String, message: String) {
        val e = Event(System.currentTimeMillis(), level, tag, message.take(500))
        // Mirror to logcat (never contains passwords; see DiagnosticsReport).
        when (level) {
            Level.ERROR -> Log.e("ezSync/$tag", e.message)
            Level.WARN -> Log.w("ezSync/$tag", e.message)
            else -> Log.i("ezSync/$tag", e.message)
        }
        _events.update { (it + e).takeLast(capacity) }
    }
}
