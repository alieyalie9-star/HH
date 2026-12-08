package com.dualnet.downloader.net

import com.dualnet.downloader.model.ConnectionMode
import com.dualnet.downloader.model.TransportType
import okhttp3.OkHttpClient

/**
 * A single network path that download connections can be bound to.
 *
 * Implementations must return an [OkHttpClient] whose sockets and DNS resolution are bound to one
 * specific [android.net.Network]. Returning `null` from [client] means the transport currently has
 * no usable network, and callers must not assume data flows through it.
 */
interface NetworkTransport {
    val type: TransportType

    fun isAvailable(): Boolean

    /** Client bound to the current network for this transport, or null when unavailable. */
    fun client(): OkHttpClient?
}

/** Supplies the transports that may be used for a given [ConnectionMode]. */
interface TransportManager {
    fun activeTransports(mode: ConnectionMode): List<NetworkTransport>

    fun status(): NetworkStatus

    /** Brings up optional networks (cellular) before a download starts. */
    suspend fun prepare(mode: ConnectionMode) = Unit

    /** Releases optional networks that were requested for a download. */
    fun releaseOptionalNetworks() = Unit
}

data class NetworkStatus(
    val wifiAvailable: Boolean = false,
    val cellularAvailable: Boolean = false,
    val cellularRequestable: Boolean = false,
    val hasSim: Boolean = false,
    val simultaneousActive: Boolean = false,
    val note: String? = null,
)
