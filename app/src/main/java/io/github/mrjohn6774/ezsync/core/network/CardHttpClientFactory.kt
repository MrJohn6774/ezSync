package io.github.mrjohn6774.ezsync.core.network

import io.github.mrjohn6774.ezsync.core.protocol.DestinationRejectedException
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * Builds OkHttp clients that can only talk to the confirmed card (spec 6.1, 12).
 *
 * - Sockets come from the card [android.net.Network]'s socket factory, so traffic never falls
 *   back to mobile data or another Wi-Fi. The process is not bound to the network.
 * - Host names resolve through the card network's DNS.
 * - Any request whose host is not the configured card host (or an address it resolved to, or
 *   the network gateway) is rejected before a socket is opened.
 * - No redirects, no proxy, no transparent retries, at most two concurrent requests.
 */
object CardHttpClientFactory {

    data class Binding(
        val socketFactory: SocketFactory,
        /** Resolves names on the card network. */
        val resolver: (String) -> List<InetAddress>,
        /** Extra literal addresses that are the card (e.g. the network's gateway). */
        val extraAllowedHosts: Set<String> = emptySet(),
    )

    fun create(baseUrl: HttpUrl, binding: Binding?): OkHttpClient {
        val allowed = mutableSetOf(baseUrl.host.lowercase())
        binding?.extraAllowedHosts?.mapTo(allowed) { it.lowercase() }

        val dns = Dns { host ->
            val literal = parseIpLiteral(host)
            val addresses = literal?.let(::listOf) ?: binding?.resolver?.invoke(host) ?: Dns.SYSTEM.lookup(host)
            if (host.equals(baseUrl.host, ignoreCase = true)) {
                synchronized(allowed) { addresses.mapNotNullTo(allowed) { it.hostAddress?.lowercase() } }
            }
            addresses
        }
        // Resolve the configured host eagerly so card-provided absolute IP links are allowed.
        runCatching { dns.lookup(baseUrl.host) }

        val guard = Interceptor { chain ->
            val url = chain.request().url
            val ok = url.scheme == "http" && url.port == baseUrl.port &&
                synchronized(allowed) { url.host.lowercase() in allowed }
            if (!ok) throw DestinationRejectedException(url.host)
            chain.proceed(chain.request())
        }

        return OkHttpClient.Builder()
            .apply { binding?.let { socketFactory(it.socketFactory) } }
            .dns(dns)
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(2, 15, TimeUnit.SECONDS))
            .dispatcher(Dispatcher().apply { maxRequests = 2; maxRequestsPerHost = 2 })
            .addInterceptor(guard)
            .addInterceptor(UserAgentInterceptor)
            .build()
    }

    private object UserAgentInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response =
            chain.proceed(chain.request().newBuilder().header("User-Agent", "ezSync").build())
    }

    /** Parses IPv4/IPv6 literals without triggering DNS. */
    fun parseIpLiteral(host: String): InetAddress? {
        val h = host.removePrefix("[").removeSuffix("]")
        val v4 = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""").matchEntire(h)
        if (v4 != null) {
            val bytes = v4.groupValues.drop(1).map { it.toInt() }
            if (bytes.any { it > 255 }) return null
            return InetAddress.getByAddress(h, bytes.map { it.toByte() }.toByteArray())
        }
        if (h.contains(':') && h.all { it.isLetterOrDigit() || it == ':' || it == '.' || it == '%' }) {
            return runCatching { InetAddress.getByName(h) }.getOrNull()
        }
        return null
    }
}
