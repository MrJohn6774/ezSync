package io.github.mrjohn6774.ezsync.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.MacAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** A Wi-Fi network Android currently has up, with what we know about it. */
data class WifiNetworkInfo(
    val network: Network,
    val ssid: String?,
    val bssid: String?,
    val linkProperties: LinkProperties?,
    val validatedInternet: Boolean,
) {
    fun routesTo(address: InetAddress): Boolean =
        linkProperties?.routes?.any { !it.isDefaultRoute && it.matches(address) } == true

    fun gateways(): Set<String> =
        linkProperties?.routes?.mapNotNull { r -> r.gateway?.takeUnless { it.isAnyLocalAddress }?.hostAddress }?.toSet().orEmpty()

    fun interfaceName(): String? = linkProperties?.interfaceName
}

sealed interface SpecifierEvent {
    data class Available(val network: Network) : SpecifierEvent
    data object Lost : SpecifierEvent
    /** The user declined, or the network was not found before the platform timeout. */
    data object Unavailable : SpecifierEvent
}

/**
 * Tracks Wi-Fi networks and obtains the card's [Network]. Never binds the whole process
 * (spec 6.1): callers get a [Network] and use its socket factory for card traffic only.
 */
class CardNetworkManager(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    private val _wifiNetworks = MutableStateFlow<Map<Network, WifiNetworkInfo>>(emptyMap())
    val wifiNetworks: StateFlow<Map<Network, WifiNetworkInfo>> = _wifiNetworks.asStateFlow()

    private inner class TrackingCallback : ConnectivityManager.NetworkCallback {
        constructor() : super()

        @RequiresApi(Build.VERSION_CODES.S)
        constructor(flags: Int) : super(flags)

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val wifi = caps.transportInfo as? WifiInfo
            _wifiNetworks.update { map ->
                val prev = map[network]
                map + (network to WifiNetworkInfo(
                    network = network,
                    ssid = wifi?.ssid?.let(::unquote)?.takeUnless { it == UNKNOWN_SSID } ?: prev?.ssid,
                    bssid = wifi?.bssid?.takeUnless { it == "02:00:00:00:00:00" } ?: prev?.bssid,
                    linkProperties = prev?.linkProperties ?: cm.getLinkProperties(network),
                    validatedInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                ))
            }
        }

        override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
            _wifiNetworks.update { map ->
                val prev = map[network] ?: WifiNetworkInfo(network, null, null, null, false)
                map + (network to prev.copy(linkProperties = lp))
            }
        }

        override fun onLost(network: Network) {
            _wifiNetworks.update { it - network }
        }
    }

    // FLAG_INCLUDE_LOCATION_INFO exposes the SSID (when location/nearby permission is granted).
    private val trackingCallback: ConnectivityManager.NetworkCallback =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            TrackingCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO)
        } else {
            TrackingCallback()
        }

    @Volatile private var tracking = false

    fun startTracking() {
        if (tracking) return
        tracking = true
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            // Cards have no internet; don't require it (and don't require VPN exclusion either).
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        cm.registerNetworkCallback(request, trackingCallback)
    }

    fun stopTracking() {
        if (!tracking) return
        tracking = false
        runCatching { cm.unregisterNetworkCallback(trackingCallback) }
        _wifiNetworks.value = emptyMap()
    }

    /**
     * Candidate networks for a card, best first: SSID match, then a route covering the card IP,
     * then any other Wi-Fi network without validated internet.
     */
    fun candidates(ssid: String, cardAddress: InetAddress?): List<WifiNetworkInfo> =
        (_wifiNetworks.value + untrackedWifiNetworks()).values.sortedByDescending { info ->
            var score = 0
            if (info.ssid != null && info.ssid == ssid) score += 4
            if (cardAddress != null && info.routesTo(cardAddress)) score += 2
            if (!info.validatedInternet) score += 1
            score
        }

    /**
     * Wi-Fi networks that [ConnectivityManager.getAllNetworks] reports but the tracking callback
     * did not. Some OEM dual-Wi-Fi implementations (e.g. ASUS "VICE_WIFI" on a second interface)
     * are not delivered to app network callbacks.
     */
    @Suppress("DEPRECATION")
    fun untrackedWifiNetworks(): Map<Network, WifiNetworkInfo> {
        val tracked = _wifiNetworks.value.keys
        return cm.allNetworks.filter { it !in tracked }.mapNotNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return@mapNotNull null
            val wifi = caps.transportInfo as? WifiInfo
            n to WifiNetworkInfo(
                network = n,
                ssid = wifi?.ssid?.let(::unquote)?.takeUnless { it == UNKNOWN_SSID },
                bssid = null,
                linkProperties = cm.getLinkProperties(n),
                validatedInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            )
        }.toMap()
    }

    /** Every network the app can see, for diagnostics. */
    @Suppress("DEPRECATION")
    fun describeAllNetworks(): List<String> = cm.allNetworks.map { n ->
        val caps = cm.getNetworkCapabilities(n)
        val lp = cm.getLinkProperties(n)
        "net $n iface=${lp?.interfaceName} addrs=${lp?.linkAddresses?.joinToString()} wifi=${caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)} " +
            "info=${caps?.transportInfo?.javaClass?.simpleName} tracked=${n in _wifiNetworks.value}"
    }

    /**
     * Quick TCP reachability check on a specific network. Returns null when reachable, otherwise
     * the failure reason. Blocking; call from an IO thread.
     */
    fun reach(network: Network, address: InetAddress, port: Int, timeoutMs: Int = 2500): String? =
        try {
            network.socketFactory.createSocket().use { s: Socket ->
                s.connect(InetSocketAddress(address, port), timeoutMs)
            }
            null
        } catch (e: Exception) {
            "${e.javaClass.simpleName}: ${e.message}"
        }

    /**
     * Assisted connection (FR-01) via [WifiNetworkSpecifier]. Android shows its own approval
     * dialog. The request stays active while the flow is collected; cancelling releases it.
     */
    fun requestNetwork(ssid: String, passphrase: String?, bssid: String?): Flow<SpecifierEvent> = callbackFlow {
        val spec = WifiNetworkSpecifier.Builder().setSsid(ssid).apply {
            if (!passphrase.isNullOrEmpty()) setWpa2Passphrase(passphrase)
            if (!bssid.isNullOrBlank()) runCatching { setBssid(MacAddress.fromString(bssid)) }
        }.build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(spec)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(SpecifierEvent.Available(network)) }
            override fun onLost(network: Network) { trySend(SpecifierEvent.Lost) }
            override fun onUnavailable() { trySend(SpecifierEvent.Unavailable) }
        }
        try {
            cm.requestNetwork(request, callback)
        } catch (e: RuntimeException) {
            // SecurityException (missing permission) or the per-app request limit: report it as a
            // failed request instead of crashing the collector's scope.
            close(e)
            return@callbackFlow
        }
        awaitClose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }

    fun linkPropertiesOf(network: Network): LinkProperties? = cm.getLinkProperties(network)

    fun binding(network: Network, extraHosts: Set<String>) = CardHttpClientFactory.Binding(
        socketFactory = network.socketFactory,
        resolver = { host -> network.getAllByName(host).toList() },
        extraAllowedHosts = extraHosts,
    )

    private companion object {
        const val UNKNOWN_SSID = "<unknown ssid>"
        fun unquote(s: String) = s.removeSurrounding("\"")
    }
}
