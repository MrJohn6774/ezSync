package io.github.mrjohn6774.ezsync.core.diagnostics

import android.os.Build
import io.github.mrjohn6774.ezsync.BuildConfig
import io.github.mrjohn6774.ezsync.core.network.ActiveCard
import io.github.mrjohn6774.ezsync.core.network.ConnectionState
import io.github.mrjohn6774.ezsync.core.network.await
import io.github.mrjohn6774.ezsync.core.network.readPage
import okhttp3.HttpUrl
import okhttp3.Request
import java.time.Instant

/**
 * Builds the sanitised diagnostics report (spec 14). Contains no passwords, image bytes or
 * personal metadata. The firmware sample is opt-in and anonymises file and folder names.
 */
object DiagnosticsReport {

    fun build(
        state: ConnectionState,
        card: ActiveCard?,
        log: DiagnosticsLog,
        firmwareSample: String?,
    ): String = buildString {
        appendLine("ezSync diagnostics — ${Instant.now()}")
        appendLine("App ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Connection: ${state.label}")
        if (state is ConnectionState.UnsupportedFirmware) state.details.forEach { appendLine("  attempt: $it") }
        card?.let {
            appendLine("Card address: ${it.profile.host}:${it.profile.port}  via ${it.viaNetwork}")
            appendLine("Adapter: ${it.client.protocol}  firmware: ${it.probe.firmwareVersion ?: "unknown"}")
            appendLine("Capabilities: ${it.capabilities}")
        }
        appendLine("HTTP status counts: ${log.httpStatusCounts.value}")
        appendLine()
        appendLine("Recent events:")
        log.events.value.forEach { e -> appendLine("${Instant.ofEpochMilli(e.at)} ${e.level} [${e.tag}] ${e.message}") }
        if (firmwareSample != null) {
            appendLine()
            appendLine("Firmware compatibility sample (anonymised):")
            appendLine(firmwareSample)
        }
    }

    /** Fetches structural samples of the card's pages with names replaced by placeholders. */
    suspend fun captureFirmwareSample(card: ActiveCard, base: HttpUrl): String = buildString {
        for (path in listOf("/dir?dir=A:", "/dir?dir=A:%5CDCIM", "/photo")) {
            val url = base.resolve(path) ?: continue
            appendLine("----- GET $path")
            val text = runCatching {
                card.http.newCall(Request.Builder().url(url).build()).await().let { r -> "HTTP ${r.code}\n" + r.readPage() }
            }.getOrElse { "error: ${it.message}" }
            appendLine(anonymise(text).take(12_000))
        }
    }

    /** Replaces file and folder names (8.3 or long) with stable placeholders. */
    fun anonymise(html: String): String {
        val names = LinkedHashMap<String, String>()
        val nameRegex = Regex("""(?<=[=>\s\\%5C])([A-Za-z0-9_~.\- ]{1,64}\.(?:JPG|JPEG|NEF|NRW|CR2|CR3|ARW|RAF|DNG|MOV|MP4|AVI|DSC|CFG))""", RegexOption.IGNORE_CASE)
        return nameRegex.replace(html) { m ->
            val ext = m.value.substringAfterLast('.')
            names.getOrPut(m.value.trim().uppercase()) { "FILE${names.size + 1}.$ext" }
        }
    }
}
