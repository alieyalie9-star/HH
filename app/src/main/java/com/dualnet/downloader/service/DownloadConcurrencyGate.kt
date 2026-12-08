package com.dualnet.downloader.service

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Limits how many downloads run at the same time. WorkManager starts one worker per download; the
 * gate keeps extra workers waiting in a low-priority foreground state instead of letting them all
 * saturate the connection budget.
 */
object DownloadConcurrencyGate {

    private val mutex = Mutex()

    @Volatile
    private var active = 0

    val activeCount: Int get() = active

    suspend fun acquire(limit: Int, timeoutMs: Long = 10 * 60_000L): Boolean {
        val effectiveLimit = limit.coerceAtLeast(1)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            var acquired = false
            mutex.withLock {
                if (active < effectiveLimit) {
                    active++
                    acquired = true
                }
            }
            if (acquired) return true
            delay(750L)
        }
        return false
    }

    suspend fun release() {
        mutex.withLock {
            if (active > 0) active--
        }
    }
}
