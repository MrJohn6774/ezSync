package io.github.mrjohn6774.ezsync.core.network

import android.Manifest
import android.net.Network
import io.github.mrjohn6774.ezsync.core.database.CardProfile
import io.github.mrjohn6774.ezsync.core.database.CardProfileDao
import io.github.mrjohn6774.ezsync.core.diagnostics.DiagnosticsLog
import io.github.mrjohn6774.ezsync.core.model.ConnectMethod
import io.github.mrjohn6774.ezsync.core.protocol.DetectionResult
import io.github.mrjohn6774.ezsync.core.protocol.ProtocolDetector
import io.github.mrjohn6774.ezsync.core.settings.CredentialStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress

/**
 * Owns the connection to one card at a time and drives [ConnectionState] (spec 6.2, 6.3).
 *
 * Network selection (profile [ConnectMethod]):
 * - AUTO (and legacy MANUAL): only use a Wi-Fi network Android already has up that reaches the
 *   card (joined in system settings, or a vendor "dual Wi-Fi" secondary connection). It never
 *   requests a network: on phones without local-only STA+STA, a WifiNetworkSpecifier request
 *   drops every Wi-Fi link (including a secondary one) to join the card on the primary radio.
 * - ASSISTED: ask Android for the network via WifiNetworkSpecifier (system approval dialog).
 *
 * After a first successful connection the manager keeps retrying with backoff until
 * [disconnect]; before that it gives up after a few attempts and reports an error.
 */
class CardConnectionManager(
    private val networks: CardNetworkManager,
    private val credentials: CredentialStore,
    private val profiles: CardProfileDao,
    private val log: DiagnosticsLog,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    /**
     * The connected card. Updated in the same step as [state] and before it, so anyone who sees
     * [ConnectionState.Connected] also sees its card. (A `stateIn` derivation lagged behind
     * [state], and screens reacting to Connected sometimes read null and skipped loading.)
     */
    private val _activeCard = MutableStateFlow<ActiveCard?>(null)
    val activeCard: StateFlow<ActiveCard?> = _activeCard.asStateFlow()

    private var stateValue: ConnectionState
        get() = _state.value
        set(value) {
            _activeCard.value = (value as? ConnectionState.Connected)?.card
            _state.value = value
        }

    private var job: Job? = null
    private val failures = Channel<String>(Channel.CONFLATED)

    /** Network from an active WifiNetworkSpecifier request, if any. */
    private val specifierNetwork = MutableStateFlow<SpecifierState>(SpecifierState.None)
    private var specifierJob: Job? = null

    private sealed interface SpecifierState {
        data object None : SpecifierState
        data object Waiting : SpecifierState
        data class Up(val network: Network) : SpecifierState
        data object Lost : SpecifierState
        data object Rejected : SpecifierState
    }

    fun connect(profile: CardProfile) {
        job?.cancel()
        releaseSpecifier()
        job = scope.launch(Dispatchers.IO) { run(profile) }
    }

    fun disconnect() {
        job?.cancel()
        job = null
        releaseSpecifier()
        (_state.value as? ConnectionState.Connected)?.card?.client?.close()
        stateValue = ConnectionState.Disconnected
        networks.stopTracking()
        log.info(TAG, "Disconnected by user")
    }

    /** Called by the sync engine or UI when a card request failed. Triggers revalidation. */
    fun reportFailure(reason: String) {
        failures.trySend(reason)
    }

    /** Suspends until connected. */
    suspend fun awaitConnected(): ActiveCard =
        state.filterIsInstance<ConnectionState.Connected>().first().card

    private suspend fun run(profile: CardProfile) {
        networks.startTracking()
        var attempt = 0
        var everConnected = false
        while (true) {
            if (attempt > 0) {
                val wait = Backoff.delayFor(attempt)
                val reason = (_state.value as? ConnectionState.ConnectionLost)?.reason
                    ?: (_state.value as? ConnectionState.Error)?.kind?.title ?: "Retrying"
                stateValue = ConnectionState.Reconnecting(attempt, System.currentTimeMillis() + wait, reason)
                delay(wait)
            } else {
                stateValue = ConnectionState.Connecting
            }

            val outcome = try {
                connectOnce(profile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                log.error(TAG, "Missing permission: ${e.message}")
                stateValue = ConnectionState.PermissionRequired(Manifest.permission.CHANGE_WIFI_STATE, e.message ?: "Permission denied")
                return
            }

            when (outcome) {
                is Outcome.Connected -> {
                    everConnected = true
                    attempt = 0
                    stateValue = ConnectionState.Connected(outcome.card)
                    profiles.markConnected(profile.id, System.currentTimeMillis())
                    log.info(TAG, "Connected via ${outcome.card.viaNetwork} using ${outcome.card.client.protocol}")
                    val reason = superviseConnection(outcome.card, outcome.network)
                    log.warn(TAG, "Connection lost: $reason")
                    outcome.card.client.close()
                    stateValue = ConnectionState.ConnectionLost(reason)
                    attempt = 1
                }
                is Outcome.Unsupported -> {
                    stateValue = ConnectionState.UnsupportedFirmware(outcome.attempts)
                    log.error(TAG, "Unsupported firmware: ${outcome.attempts.joinToString("; ")}")
                    return
                }
                is Outcome.Failed -> {
                    log.warn(TAG, "Connect attempt ${attempt + 1} failed: ${outcome.kind.title} ${outcome.detail.orEmpty()}")
                    stateValue = ConnectionState.Error(outcome.kind, outcome.detail)
                    if (outcome.fatal || (!everConnected && attempt + 1 >= INITIAL_ATTEMPTS)) return
                    attempt++
                }
            }
        }
    }

    private sealed interface Outcome {
        data class Connected(val card: ActiveCard, val network: Network) : Outcome
        data class Unsupported(val attempts: List<String>) : Outcome
        data class Failed(val kind: ErrorKind, val detail: String? = null, val fatal: Boolean = false) : Outcome
    }

    private suspend fun connectOnce(profile: CardProfile): Outcome {
        val baseUrl = baseUrlOf(profile) ?: return Outcome.Failed(ErrorKind.OTHER, "Invalid host '${profile.host}'", fatal = true)
        val cardIp = CardHttpClientFactory.parseIpLiteral(profile.host)

        var network: Network? = null
        var via = ""
        if (profile.connectMethod != ConnectMethod.ASSISTED) {
            network = findExistingNetwork(profile, cardIp)?.also { via = "existing Wi-Fi (${it.second})" }?.first
        }
        if (network == null && profile.connectMethod == ConnectMethod.ASSISTED) {
            when (val s = obtainSpecifierNetwork(profile)) {
                is SpecifierState.Up -> { network = s.network; via = "requested Wi-Fi" }
                SpecifierState.Rejected -> return Outcome.Failed(ErrorKind.APPROVAL_REJECTED, fatal = true)
                else -> Unit
            }
        }
        if (network == null) return Outcome.Failed(ErrorKind.CARD_NOT_DETECTED, "No Wi-Fi network reaches ${profile.host}")

        stateValue = ConnectionState.Probing
        val gateways = networks.linkPropertiesOf(network)?.routes
            ?.mapNotNull { it.gateway?.takeUnless { g -> g.isAnyLocalAddress }?.hostAddress }?.toSet().orEmpty()
        val http = CardHttpClientFactory.create(baseUrl, networks.binding(network, gateways))
        return try {
            when (val r = ProtocolDetector(http, baseUrl).detect(profile.protocolType)) {
                is DetectionResult.Supported -> {
                    r.probe.notes.forEach { log.info(TAG, it) }
                    r.probe.firmwareVersion?.let { log.info(TAG, "Firmware: $it") }
                    Outcome.Connected(ActiveCard(profile, r.client, http, r.probe, via), network)
                }
                is DetectionResult.Unsupported -> Outcome.Unsupported(r.attempts)
            }
        } catch (e: IOException) {
            Outcome.Failed(ErrorKind.SERVER_UNREACHABLE, e.message ?: e.javaClass.simpleName)
        }
    }

    /** Returns a network that can open a TCP connection to the card, and a label for it. */
    private suspend fun findExistingNetwork(profile: CardProfile, cardIp: InetAddress?): Pair<Network, String>? =
        withContext(Dispatchers.IO) {
            // Give the tracking callback a moment to report networks after registration.
            withTimeoutOrNull(1500) { networks.wifiNetworks.filter { it.isNotEmpty() }.first() }
            networks.describeAllNetworks().forEach { log.info(TAG, "Visible: $it") }
            val all = networks.candidates(profile.ssid, cardIp)
            if (all.isEmpty()) log.warn(TAG, "No Wi-Fi networks visible to the app")
            for (info in all.take(4)) {
                val label = "${info.ssid ?: "?"} (${info.interfaceName() ?: "?"}, net ${info.network})"
                val address = cardIp ?: runCatching { info.network.getByName(profile.host) }.getOrNull()
                if (address == null) {
                    log.info(TAG, "Candidate $label: cannot resolve ${profile.host}")
                    continue
                }
                val reach = networks.reach(info.network, address, profile.port)
                log.info(TAG, "Candidate $label routesToCard=${info.routesTo(address)}: ${reach ?: "reachable"}")
                if (reach == null) return@withContext info.network to (info.ssid ?: info.interfaceName() ?: "Wi-Fi")
            }
            null
        }

    private suspend fun obtainSpecifierNetwork(profile: CardProfile): SpecifierState {
        (specifierNetwork.value as? SpecifierState.Up)?.let { return it }
        releaseSpecifier()
        stateValue = ConnectionState.AwaitingApproval
        specifierNetwork.value = SpecifierState.Waiting
        val password = credentials.getPassword(profile.id)
        specifierJob = scope.launch {
            try {
                networks.requestNetwork(profile.ssid, password, profile.bssid).collect { e ->
                    specifierNetwork.value = when (e) {
                        is SpecifierEvent.Available -> SpecifierState.Up(e.network)
                        SpecifierEvent.Lost -> SpecifierState.Lost
                        SpecifierEvent.Unavailable -> SpecifierState.Rejected
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.error(TAG, "Wi-Fi connection request failed: ${e.javaClass.simpleName}: ${e.message}")
                specifierNetwork.value = SpecifierState.Rejected
            }
        }
        val result = withTimeoutOrNull(APPROVAL_TIMEOUT_MS) {
            specifierNetwork.first { it is SpecifierState.Up || it is SpecifierState.Rejected }
        } ?: SpecifierState.Rejected
        if (result is SpecifierState.Rejected) releaseSpecifier()
        stateValue = ConnectionState.Connecting
        return result
    }

    private fun releaseSpecifier() {
        specifierJob?.cancel()
        specifierJob = null
        specifierNetwork.value = SpecifierState.None
    }

    /** Suspends while the connection is healthy; returns the reason it ended. */
    private suspend fun superviseConnection(card: ActiveCard, network: Network): String = coroutineScope {
        while (failures.tryReceive().isSuccess) Unit // drop failures from before this connection
        val gone = async { awaitNetworkGone(network); "Wi-Fi network went away" }
        try {
            var reason: String? = null
            while (reason == null) {
                val event = select {
                    failures.onReceive { "request failed: $it" }
                    gone.onAwait { it }
                }
                if (gone.isCompleted || !verify(card)) {
                    reason = event
                } else {
                    log.info(TAG, "Card still reachable after ${event.removePrefix("request failed: ")}")
                }
            }
            reason
        } finally {
            gone.cancel()
        }
    }

    private suspend fun awaitNetworkGone(network: Network) {
        // The tracker is only authoritative for networks it has seen (local-only networks may be hidden).
        val seen = withTimeoutOrNull(3000) { networks.wifiNetworks.first { network in it } } != null
        val trackerGone = if (seen) networks.wifiNetworks.filter { network !in it }.map { } else emptyFlow()
        val specifierGone = specifierNetwork
            .filter { it is SpecifierState.Lost || it is SpecifierState.Rejected }.map { }
        merge(trackerGone, specifierGone).first()
    }

    private suspend fun verify(card: ActiveCard): Boolean = withContext(Dispatchers.IO) {
        withTimeoutOrNull(8000) {
            runCatching {
                val base = baseUrlOf(card.profile)!!
                card.http.newCall(Request.Builder().url(base).get().build()).await().use { true }
            }.getOrDefault(false)
        } ?: false
    }

    companion object {
        private const val TAG = "Connection"
        private const val INITIAL_ATTEMPTS = 3
        private const val APPROVAL_TIMEOUT_MS = 90_000L

        fun baseUrlOf(profile: CardProfile): HttpUrl? = runCatching {
            HttpUrl.Builder().scheme("http").host(profile.host.trim()).port(profile.port).build()
        }.getOrNull()
    }
}
