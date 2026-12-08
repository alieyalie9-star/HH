package com.dualnet.downloader.engine

import com.dualnet.downloader.model.TransportType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLongArray

/**
 * Shared work queue for all segment workers. Each segment is handed out at most once at a time,
 * progress is updated atomically from download threads, and released segments go back to the
 * front of the queue so a failing transport does not stall the others.
 */
internal class SegmentState(seed: List<Segment>) {

    private val mutex = Mutex()
    private val base: List<Segment> = seed.toList()
    private val progress = AtomicLongArray(seed.size).also { array ->
        seed.forEachIndexed { index, segment ->
            array.set(index, segment.downloadedBytes.coerceIn(0L, segment.length))
        }
    }
    private val inFlight = BooleanArray(seed.size)
    private val pending = ArrayDeque<Int>()
    private val retireTokens = ConcurrentHashMap<TransportType, AtomicInteger>()

    init {
        seed.forEach { segment ->
            if (!segment.isComplete) pending.addLast(segment.index)
        }
    }

    fun segment(index: Int): Segment = base[index].copy(downloadedBytes = progressOf(index))

    fun progressOf(index: Int): Long = progress.get(index).coerceIn(0L, base[index].length)

    fun addProgress(index: Int, downloadedBytes: Long) {
        progress.set(index, downloadedBytes.coerceIn(0L, base[index].length))
    }

    fun totalBytesFor(type: TransportType): Long = 0L

    suspend fun take(): Segment? = mutex.withLock {
        while (pending.isNotEmpty()) {
            val index = pending.removeFirst()
            if (!inFlight[index] && progressOf(index) < base[index].length) {
                inFlight[index] = true
                return segment(index)
            }
        }
        null
    }

    suspend fun complete(index: Int) = mutex.withLock {
        if (inFlight[index]) {
            inFlight[index] = false
        }
    }

    suspend fun release(index: Int) = mutex.withLock {
        if (inFlight[index]) {
            inFlight[index] = false
            if (progressOf(index) < base[index].length) pending.addFirst(index)
        }
    }

    suspend fun isFinished(): Boolean = mutex.withLock {
        pending.isEmpty() && !inFlight.any { it }
    }

    suspend fun snapshot(): List<Segment> = mutex.withLock {
        base.indices.map { segment(it) }
    }

    suspend fun totalDownloaded(): Long = mutex.withLock {
        base.indices.sumOf { progressOf(it) }
    }

    suspend fun markAllCompleteFromProgress() = mutex.withLock {
        base.indices.forEach { inFlight[it] = false }
        pending.clear()
    }

    fun requestRetire(type: TransportType, count: Int) {
        retireTokens.computeIfAbsent(type) { AtomicInteger() }.addAndGet(count)
    }

    fun takeRetire(type: TransportType): Boolean {
        val counter = retireTokens[type] ?: return false
        while (true) {
            val value = counter.get()
            if (value <= 0) return false
            if (counter.compareAndSet(value, value - 1)) return true
        }
    }
}
