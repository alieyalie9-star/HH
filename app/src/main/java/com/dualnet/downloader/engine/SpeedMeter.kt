package com.dualnet.downloader.engine

import com.dualnet.downloader.model.TransportType
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Measures bytes per second per transport. Totals are accumulated lock-free from download threads;
 * [snapshot] converts the deltas between two calls into an exponentially smoothed rate. A transport
 * that stops transferring data drops to zero after [idleTimeoutMs], so the UI never shows a stale
 * speed for a dead connection.
 */
class SpeedMeter(
    private val clock: () -> Long = System::currentTimeMillis,
    private val smoothing: Double = 0.45,
    private val idleTimeoutMs: Long = 1500L,
) {
    private val totals = ConcurrentHashMap<TransportType, AtomicLong>()
    private val lastTotals = ConcurrentHashMap<TransportType, Long>()
    private val smoothed = ConcurrentHashMap<TransportType, Double>()
    private val lastActivityAt = ConcurrentHashMap<TransportType, Long>()
    private var lastSnapshotAt: Long = clock()

    fun add(type: TransportType, bytes: Int) {
        if (bytes <= 0) return
        totals.computeIfAbsent(type) { AtomicLong() }.addAndGet(bytes.toLong())
        lastActivityAt[type] = clock()
    }

    fun totalBytes(type: TransportType): Long = totals[type]?.get() ?: 0L

    /** Returns measured bytes/second per transport and advances the sampling window. */
    @Synchronized
    fun snapshot(): Map<TransportType, Double> {
        val now = clock()
        val elapsed = (now - lastSnapshotAt).coerceAtLeast(1L)
        val result = HashMap<TransportType, Double>(2)
        for (type in TransportType.entries) {
            val total = totals[type]?.get() ?: continue
            val previous = lastTotals[type] ?: 0L
            val delta = (total - previous).coerceAtLeast(0L)
            val lastActivity = lastActivityAt[type] ?: 0L
            val idle = delta == 0L && now - lastActivity >= idleTimeoutMs
            val value = if (idle) {
                0.0
            } else {
                val instant = delta * 1000.0 / elapsed
                val previousSpeed = smoothed[type] ?: instant
                if (previousSpeed == 0.0) instant else smoothing * instant + (1.0 - smoothing) * previousSpeed
            }
            smoothed[type] = value
            result[type] = value
            lastTotals[type] = total
        }
        lastSnapshotAt = now
        return result
    }

    @Synchronized
    fun current(type: TransportType): Double = smoothed[type] ?: 0.0
}
