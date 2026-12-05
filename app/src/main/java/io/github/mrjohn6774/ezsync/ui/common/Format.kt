package io.github.mrjohn6774.ezsync.ui.common

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

object Format {
    private val dateTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    private val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
    private val time = DateTimeFormatter.ofPattern("HH:mm:ss")

    fun bytes(b: Long?): String {
        if (b == null) return "—"
        if (b < 1024) return "$b B"
        val kb = b / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    fun speed(bytesPerSecond: Double): String =
        if (bytesPerSecond <= 0) "—" else "${bytes(bytesPerSecond.toLong())}/s"

    fun duration(seconds: Long?): String {
        if (seconds == null || seconds < 0) return "—"
        return if (seconds < 60) "${seconds}s" else "${seconds / 60}m ${seconds % 60}s"
    }

    fun dateTime(epochMs: Long?): String =
        epochMs?.let { dateTime.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: "—"

    fun date(epochMs: Long): String = date.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

    fun time(epochMs: Long): String = time.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))
}
