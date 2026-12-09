package io.github.siteblocker.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import java.net.InetAddress

/**
 * The resolvers allowed queries are forwarded to: the current Wi-Fi or mobile
 * network's own DNS first, then public resolvers as a fallback.
 *
 * Using the network's DNS keeps local names (routers, company intranets) and
 * captive portals working, and gets CDN answers close to the user's ISP.
 */
class Upstreams(context: Context) {

    companion object {
        private val FALLBACK: List<InetAddress> =
            listOf("1.1.1.1", "8.8.8.8").map { InetAddress.getByName(it) }
        /**
         * Resolvers that answer adult and malware sites with 0.0.0.0: Cloudflare
         * for Families, then CleanBrowsing's adult filter. Used instead of the
         * network's DNS while illegal and adult sites are blocked.
         */
        private val FAMILY: List<InetAddress> =
            listOf("1.1.1.3", "1.0.0.3", "185.228.168.10", "185.228.169.11").map { InetAddress.getByName(it) }
        private const val CACHE_MS = 60_000L
        private const val MAX_NETWORK_SERVERS = 2
    }

    private val cm = context.getSystemService(ConnectivityManager::class.java)

    @Volatile
    private var cached: List<InetAddress>? = null

    @Volatile
    private var cachedAt = 0L

    // Any change to a real network drops the cached list; the next query rebuilds it.
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = invalidate()
        override fun onLost(network: Network) = invalidate()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = invalidate()
    }
    private var registered = false

    fun start() {
        if (registered || cm == null) return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        try {
            cm.registerNetworkCallback(request, callback)
            registered = true
        } catch (_: RuntimeException) {
            // Too many callbacks or no permission: fall back to the cache timeout alone.
        }
    }

    fun stop() {
        if (!registered) return
        try {
            cm?.unregisterNetworkCallback(callback)
        } catch (_: IllegalArgumentException) {
        }
        registered = false
    }

    fun servers(family: Boolean = false): List<InetAddress> {
        if (family) return FAMILY
        val now = SystemClock.elapsedRealtime()
        cached?.let { if (now - cachedAt < CACHE_MS) return it }
        val list = (networkServers().take(MAX_NETWORK_SERVERS) + FALLBACK).distinct()
        cached = list
        cachedAt = now
        return list
    }

    private fun invalidate() {
        cached = null
    }

    /** DNS servers of the network apps would use without the VPN, best guess first. */
    @Suppress("DEPRECATION") // allNetworks is the only way to see non-default networks below API 31
    private fun networkServers(): List<InetAddress> {
        val cm = cm ?: return emptyList()
        val candidates = cm.allNetworks.mapNotNull { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@mapNotNull null
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return@mapNotNull null
            network to caps
        }
        // Android prefers validated Wi-Fi/Ethernet over mobile data; follow the same order.
        val best = candidates.maxByOrNull { (_, caps) ->
            var score = 0
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) score += 4
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            ) {
                score += 2
            }
            score
        } ?: return emptyList()
        return cm.getLinkProperties(best.first)?.dnsServers.orEmpty()
            .filterNot { it.isAnyLocalAddress || it.isLoopbackAddress }
    }
}
