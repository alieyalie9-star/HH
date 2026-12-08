package com.dualnet.downloader.net.android

import android.net.Network
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Builds HTTP clients whose TCP sockets and DNS lookups are bound to one specific [Network].
 *
 * This is the documented alternative to `bindProcessToNetwork`: each transport keeps its own
 * client, so Wi-Fi and cellular requests are routed independently inside the same process.
 */
object TransportHttp {

    fun clientFor(network: Network): OkHttpClient = OkHttpClient.Builder()
        .socketFactory(network.socketFactory)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                network.getAllByName(hostname).toList()
        })
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
}
