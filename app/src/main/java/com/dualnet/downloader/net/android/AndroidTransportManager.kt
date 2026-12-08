package com.dualnet.downloader.net.android

import android.content.Context
import android.net.ConnectivityManager
import android.telephony.TelephonyManager
import com.dualnet.downloader.model.ConnectionMode
import com.dualnet.downloader.model.TransportType
import com.dualnet.downloader.net.NetworkStatus
import com.dualnet.downloader.net.NetworkTransport
import com.dualnet.downloader.net.TransportManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class TransportProbeResult(
    val type: TransportType,
    val available: Boolean,
    val reachable: Boolean,
    val latencyMs: Long,
    val httpCode: Int? = null,
    val detail: String? = null,
)

data class NetworkDiagnostics(
    val wifi: TransportProbeResult,
    val cellular: TransportProbeResult,
    val bothReachable: Boolean,
    val checkedAt: Long = System.currentTimeMillis(),
)

class AndroidTransportManager(context: Context) : TransportManager {

    private val connectivityManager =
        context.getSystemService(ConnectivityManager::class.java)
    private val telephonyManager = context.getSystemService(TelephonyManager::class.java)

    val wifi: WifiTransport = WifiTransport(connectivityManager)
    val cellular: CellularTransport = CellularTransport(connectivityManager, telephonyManager)

    override fun activeTransports(mode: ConnectionMode): List<NetworkTransport> = buildList {
        if (wifi.isAvailable()) add(wifi)
        if (mode.usesCellular && cellular.isAvailable()) add(cellular)
    }

    override suspend fun prepare(mode: ConnectionMode) {
        if (mode.usesCellular) {
            cellular.ensureNetwork()
        }
    }

    override fun releaseOptionalNetworks() {
        cellular.releaseRequest()
    }

    override fun status(): NetworkStatus {
        val wifiAvailable = wifi.isAvailable()
        val cellularAvailable = cellular.existingNetwork() != null
        val hasSim = cellular.hasSim()
        val note = when {
            !wifiAvailable && !cellularAvailable -> "هیچ شبکه فعالی متصل نیست."
            wifiAvailable && !hasSim -> "سیم‌کارت فعالی شناسایی نشد؛ فقط وای‌فای در دسترس است."
            else -> cellular.lastRequestError
        }
        return NetworkStatus(
            wifiAvailable = wifiAvailable,
            cellularAvailable = cellularAvailable,
            cellularRequestable = hasSim,
            hasSim = hasSim,
            simultaneousActive = wifiAvailable && cellularAvailable,
            note = note,
        )
    }

    /**
     * Sends one small request through each transport at the same time. This is real evidence of
     * simultaneous path availability, not a guess based on capability flags.
     */
    suspend fun diagnose(url: String): NetworkDiagnostics = coroutineScope {
        val wifiProbe = async(Dispatchers.IO) { probeTransport(wifi.client(), TransportType.WIFI, url) }
        val cellularProbe = async(Dispatchers.IO) {
            probeTransport(cellular.client(), TransportType.CELLULAR, url)
        }
        val wifiResult = wifiProbe.await()
        val cellularResult = cellularProbe.await()
        NetworkDiagnostics(
            wifi = wifiResult,
            cellular = cellularResult,
            bothReachable = wifiResult.reachable && cellularResult.reachable,
        )
    }

    private suspend fun probeTransport(
        baseClient: OkHttpClient?,
        type: TransportType,
        url: String,
    ): TransportProbeResult = withContext(Dispatchers.IO) {
        if (baseClient == null) {
            return@withContext TransportProbeResult(
                type = type,
                available = false,
                reachable = false,
                latencyMs = 0L,
                detail = "شبکه در دسترس نیست.",
            )
        }
        val client = baseClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-0")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", "DualNetDownloader/1.0 (Android)")
            .get()
            .build()
        val started = System.currentTimeMillis()
        try {
            client.newCall(request).execute().use { response ->
                TransportProbeResult(
                    type = type,
                    available = true,
                    reachable = response.isSuccessful || response.code == 416,
                    latencyMs = System.currentTimeMillis() - started,
                    httpCode = response.code,
                    detail = null,
                )
            }
        } catch (e: IOException) {
            TransportProbeResult(
                type = type,
                available = true,
                reachable = false,
                latencyMs = System.currentTimeMillis() - started,
                detail = e.message ?: "خطای شبکه",
            )
        }
    }
}
