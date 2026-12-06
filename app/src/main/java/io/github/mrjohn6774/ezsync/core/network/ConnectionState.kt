package io.github.mrjohn6774.ezsync.core.network

import io.github.mrjohn6774.ezsync.core.database.CardProfile
import io.github.mrjohn6774.ezsync.core.model.CardCapabilities
import io.github.mrjohn6774.ezsync.core.protocol.CardClient
import io.github.mrjohn6774.ezsync.core.protocol.ProbeResult
import okhttp3.OkHttpClient

/** A verified, usable connection to a card. */
data class ActiveCard(
    val profile: CardProfile,
    val client: CardClient,
    val http: OkHttpClient,
    val probe: ProbeResult,
    val viaNetwork: String,
) {
    val capabilities: CardCapabilities get() = client.getCapabilities()
}

enum class ErrorKind(val title: String, val action: String) {
    CARD_NOT_DETECTED("Card not detected", "Check the camera is on, then join the card's Wi-Fi in Android settings (main or secondary Wi-Fi)."),
    SERVER_UNREACHABLE("Card's web server unreachable", "Reconnect to the card's Wi-Fi."),
    APPROVAL_REJECTED("Connection not approved", "Tap Connect and approve the Wi-Fi request."),
    UNSUPPORTED_FIRMWARE("Unsupported card firmware", "Export protocol diagnostics from Settings."),
    OTHER("Connection error", "Try again."),
}

/** Network-level state of the card connection (spec 6.2). Sync activity is reported separately. */
sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object AwaitingApproval : ConnectionState
    data object Connecting : ConnectionState
    data object Probing : ConnectionState
    data class Connected(val card: ActiveCard) : ConnectionState
    data class ConnectionLost(val reason: String) : ConnectionState
    data class Reconnecting(val attempt: Int, val nextRetryAt: Long, val reason: String) : ConnectionState
    data class PermissionRequired(val permission: String, val reason: String) : ConnectionState
    data class UnsupportedFirmware(val details: List<String>) : ConnectionState
    data class Error(val kind: ErrorKind, val detail: String? = null) : ConnectionState

    val label: String
        get() = when (this) {
            Disconnected -> "Disconnected"
            AwaitingApproval -> "Waiting for approval"
            Connecting -> "Connecting"
            Probing -> "Checking card"
            is Connected -> "Connected"
            is ConnectionLost -> "Connection lost"
            is Reconnecting -> "Reconnecting"
            is PermissionRequired -> "Permission required"
            is UnsupportedFirmware -> "Unsupported firmware"
            is Error -> kind.title
        }

    val isBusy: Boolean get() = this is AwaitingApproval || this is Connecting || this is Probing || this is Reconnecting
}

/** Retry delays from spec 6.3: 2, 5, 10, 20, then 30 seconds. */
object Backoff {
    private val steps = longArrayOf(2_000, 5_000, 10_000, 20_000, 30_000)
    fun delayFor(attempt: Int): Long = steps[(attempt - 1).coerceIn(0, steps.lastIndex)]
}
