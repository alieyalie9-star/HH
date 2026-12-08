package com.dualnet.downloader.net.android

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import com.dualnet.downloader.model.TransportType
import com.dualnet.downloader.net.NetworkTransport
import okhttp3.OkHttpClient

/** Downloads that must use the Wi-Fi interface. */
class WifiTransport(private val connectivityManager: ConnectivityManager) : NetworkTransport {

    override val type: TransportType = TransportType.WIFI

    private val lock = Any()
    private var cachedNetwork: Network? = null
    private var cachedClient: OkHttpClient? = null
    private var lastCheckAt = 0L
    private var lastAvailable = false

    override fun isAvailable(): Boolean = findNetwork() != null

    override fun client(): OkHttpClient? {
        val network = findNetwork() ?: return null
        synchronized(lock) {
            val existing = cachedClient
            if (existing != null && cachedNetwork == network) return existing
            val client = TransportHttp.clientFor(network)
            cachedNetwork = network
            cachedClient = client
            return client
        }
    }

    fun currentNetwork(): Network? = findNetwork()

    private fun findNetwork(): Network? {
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (now - lastCheckAt < 800L) return if (lastAvailable) cachedNetwork else null
        }
        val active = connectivityManager.activeNetwork
        val activeCaps = active?.let { connectivityManager.getNetworkCapabilities(it) }
        val network = if (active != null && hasWifiInternet(activeCaps)) {
            active
        } else {
            connectivityManager.allNetworks.firstOrNull { candidate ->
                hasWifiInternet(connectivityManager.getNetworkCapabilities(candidate))
            }
        }
        synchronized(lock) {
            lastCheckAt = now
            lastAvailable = network != null
            if (network != null) cachedNetwork = network
            if (network == null) cachedClient = null
        }
        return network
    }

    private fun hasWifiInternet(capabilities: NetworkCapabilities?): Boolean {
        if (capabilities == null) return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
