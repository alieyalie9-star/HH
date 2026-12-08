package com.dualnet.downloader.engine

import okhttp3.Call
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks in-flight HTTP calls so the engine can abort sockets immediately when the download is
 * paused, cancelled, or loses its network. Without this a blocking socket read would keep the
 * worker alive until its read timeout.
 */
class ActiveCalls {
    private val calls = ConcurrentHashMap.newKeySet<Call>()

    @Volatile
    private var closed = false

    fun execute(client: okhttp3.OkHttpClient, request: okhttp3.Request): okhttp3.Response {
        val call = client.newCall(request)
        if (closed) {
            call.cancel()
            throw java.io.IOException("download cancelled")
        }
        calls.add(call)
        try {
            return call.execute()
        } finally {
            calls.remove(call)
        }
    }

    fun cancelAll() {
        closed = true
        for (call in calls) {
            call.cancel()
        }
        calls.clear()
    }
}
