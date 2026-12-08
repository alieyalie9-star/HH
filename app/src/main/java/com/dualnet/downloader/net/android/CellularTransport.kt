package com.dualnet.downloader.net.android

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.telephony.TelephonyManager
import com.dualnet.downloader.model.TransportType
import com.dualnet.downloader.net.NetworkTransport
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import kotlin.coroutines.resume

/**
 * Downloads that must use mobile data.
 *
 * Android only keeps a cellular network up while Wi-Fi is active when something asks for it, so
 * [ensureNetwork] uses `ConnectivityManager.requestNetwork` for a cellular network with INTERNET
 * capability. The request is held for the duration of the download and released afterwards.
 */
class CellularTransport(
    private val connectivityManager: ConnectivityManager,
    private val telephonyManager: TelephonyManager?,
) : NetworkTransport {

    override val type: TransportType = TransportType.CELLULAR

    private val lock = Any()
    private var requestedNetwork: Network? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var cachedClient: OkHttpClient? = null
    private var cachedClientNetwork: Network? = null

    /** Last error from a cellular network request, surfaced honestly in the UI. */
    @Volatile
    var lastRequestError: String? = null
        private set

    fun hasSim(): Boolean = try {
        val state = telephonyManager?.simState
        state != null && state != TelephonyManager.SIM_STATE_ABSENT && state != TelephonyManager.SIM_STATE_UNKNOWN
    } catch (_: SecurityException) {
        true
    }

    fun existingNetwork(): Network? {
        synchronized(lock) {
            requestedNetwork?.let { if (isUsable(it)) return it }
        }
        return connectivityManager.allNetworks.firstOrNull { isUsable(it) }
    }

    override fun isAvailable(): Boolean = existingNetwork() != null

    override fun client(): OkHttpClient? {
        val network = existingNetwork() ?: return null
        synchronized(lock) {
            val existing = cachedClient
            if (existing != null && cachedClientNetwork == network) return existing
            val client = TransportHttp.clientFor(network)
            cachedClient = client
            cachedClientNetwork = network
            return client
        }
    }

    /**
     * Returns a usable cellular network, asking the platform to bring mobile data up when needed.
     * Returns null when the device has no SIM, mobile data is disabled, or the carrier/OEM does not
     * allow a second concurrent network.
     */
    suspend fun ensureNetwork(timeoutMs: Long = 10_000L): Network? {
        existingNetwork()?.let {
            lastRequestError = null
            return it
        }
        if (!hasSim()) {
            lastRequestError = "سیم‌کارت فعال شناسایی نشد."
            return null
        }
        val network = withTimeoutOrNull(timeoutMs + 2_000L) {
            suspendCancellableCoroutine<Network?> { continuation ->
                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                val networkCallback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        synchronized(lock) { requestedNetwork = network }
                        lastRequestError = null
                        if (continuation.isActive) continuation.resume(network)
                    }

                    override fun onLost(network: Network) {
                        synchronized(lock) {
                            if (requestedNetwork == network) {
                                requestedNetwork = null
                                cachedClient = null
                                cachedClientNetwork = null
                            }
                        }
                    }

                    override fun onUnavailable() {
                        lastRequestError =
                            "شبکه داده همراه در دسترس نیست (داده همراه خاموش است یا اپراتور اجازه نمی‌دهد)."
                        if (continuation.isActive) continuation.resume(null)
                    }
                }
                synchronized(lock) { callback = networkCallback }
                try {
                    // The coroutine timeout below unregisters the callback if the network never appears.
                    connectivityManager.requestNetwork(request, networkCallback)
                } catch (e: SecurityException) {
                    lastRequestError = "دسترسی به شبکه داده همراه داده نشد."
                    if (continuation.isActive) continuation.resume(null)
                } catch (e: IllegalArgumentException) {
                    lastRequestError = "درخواست شبکه داده همراه ممکن نیست."
                    if (continuation.isActive) continuation.resume(null)
                }
                continuation.invokeOnCancellation { releaseRequest() }
            }
        }
        if (network == null && lastRequestError == null) {
            lastRequestError = "شبکه داده همراه در زمان مقرر فعال نشد."
        }
        return network
    }

    fun releaseRequest() {
        synchronized(lock) {
            val current = callback ?: return
            callback = null
            requestedNetwork = null
            cachedClient = null
            cachedClientNetwork = null
            runCatching { connectivityManager.unregisterNetworkCallback(current) }
        }
    }

    private fun isUsable(network: Network): Boolean {
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
