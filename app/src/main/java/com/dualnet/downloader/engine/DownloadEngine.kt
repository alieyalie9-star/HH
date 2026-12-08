package com.dualnet.downloader.engine

import com.dualnet.downloader.model.TransportType
import com.dualnet.downloader.net.NetworkTransport
import com.dualnet.downloader.net.TransportManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * The download engine.
 *
 * Flow:
 * 1. Probe the remote file with `Range: bytes=0-0` over an available transport.
 * 2. If the server really supports ranges, split the file into disjoint segments.
 * 3. Run one worker loop per transport connection; workers pull segments from a shared queue, so
 *    faster transports naturally complete more segments.
 * 4. Every ~400 ms the connection counts are re-balanced using measured per-transport throughput.
 * 5. All bytes are written at their absolute file offset; the file is verified before completion.
 *
 * The engine is platform independent: transports are supplied through [TransportManager].
 */
class DownloadEngine(
    private val transportManager: TransportManager,
    private val partFileStore: PartFileStore,
    private val prober: RangeProber = RangeProber(),
    private val segmentDownloader: SegmentDownloader = SegmentDownloader(),
    private val singleStreamDownloader: SingleStreamDownloader = SingleStreamDownloader(),
    private val allocator: AdaptiveAllocator = AdaptiveAllocator(),
    private val speedMeter: SpeedMeter = SpeedMeter(),
    private val clock: () -> Long = System::currentTimeMillis,
) {

    suspend fun run(request: EngineRequest, listener: DownloadListener): EngineResult {
        var restarted = false
        while (true) {
            val result = runOnce(request, listener, fresh = restarted)
            if (result is EngineResult.Failed &&
                result.error.kind == ErrorKind.REMOTE_CHANGED &&
                request.restartOnRemoteChange &&
                !restarted
            ) {
                restarted = true
                partFileStore.partFile(request.downloadId).delete()
                listener.onEvent("نسخه فایل روی سرور تغییر کرده است؛ دانلود از ابتدا آغاز شد.")
                continue
            }
            return result
        }
    }

    private suspend fun runOnce(
        request: EngineRequest,
        listener: DownloadListener,
        fresh: Boolean,
    ): EngineResult {
        val transports = availableTransports(request.mode)
        if (transports.isEmpty()) {
            return EngineResult.NetworkLost(
                info = null,
                segments = request.segments,
                message = "هیچ شبکه فعالی برای دانلود در دسترس نیست.",
            )
        }

        val info = try {
            probe(transports, request.url)
        } catch (e: DownloadException) {
            return EngineResult.Failed(e, null, request.segments)
        }
        listener.onInfo(info)

        val remoteChanged = isRemoteChanged(request, info)
        if (!fresh && remoteChanged && request.segments.any { it.downloadedBytes > 0L }) {
            return EngineResult.Failed(
                DownloadException(ErrorKind.REMOTE_CHANGED, "نسخه فایل روی سرور تغییر کرده است."),
                info,
                request.segments,
            )
        }

        val partFile = partFileStore.partFile(request.downloadId)
        if (info.length == 0L) {
            partFile.parentFile?.mkdirs()
            partFile.writeBytes(ByteArray(0))
            return EngineResult.Completed(info, partFile, emptyList(), usedCellular = false)
        }

        if (info.length > 0L) {
            val usable = partFile.parentFile?.usableSpace ?: Long.MAX_VALUE
            if (usable in 1 until info.length) {
                return EngineResult.Failed(
                    DownloadException(
                        ErrorKind.NO_SPACE,
                        "فضای ذخیره‌سازی کافی نیست. مورد نیاز: $info.length بایت.",
                    ),
                    info,
                    request.segments,
                )
            }
        }

        if (!info.rangeSupported || info.length <= 0L) {
            return downloadSingleStream(request, info, partFile, listener)
        }

        val resumeSegments = request.segments
        val segments = if (!fresh && resumeSegments.isNotEmpty() &&
            SegmentPlanner.coversExactly(resumeSegments, info.length)
        ) {
            resumeSegments
        } else {
            SegmentPlanner.plan(info.length, request.minSegmentBytes, request.maxSegments)
        }

        val multiResult = downloadSegments(request, info, segments, partFile, listener)
        if (multiResult is EngineResult.Failed &&
            multiResult.error.kind == ErrorKind.RANGE_UNSUPPORTED
        ) {
            // The server advertised ranges but answered with a complete 200 body. Never append that
            // body into the partial file: restart safely as a single stream.
            listener.onEvent("سرور درخواست بازه را نادیده گرفت؛ دانلود تک‌اتصالی آغاز شد.")
            return downloadSingleStream(
                request = request,
                info = info.copy(rangeSupported = false),
                partFile = partFile,
                listener = listener,
            )
        }
        return multiResult
    }

    private fun isRemoteChanged(request: EngineRequest, info: RemoteFileInfo): Boolean {
        val etagChanged = !request.expectedEtag.isNullOrBlank() &&
            !info.etag.isNullOrBlank() &&
            request.expectedEtag != info.etag
        val lastModifiedChanged = request.expectedEtag.isNullOrBlank() &&
            !request.expectedLastModified.isNullOrBlank() &&
            !info.lastModified.isNullOrBlank() &&
            request.expectedLastModified != info.lastModified
        val lengthChanged = request.expectedLength > 0L &&
            info.length > 0L &&
            request.expectedLength != info.length
        return etagChanged || lastModifiedChanged || lengthChanged
    }

    private fun probe(transports: List<NetworkTransport>, url: String): RemoteFileInfo {
        var lastError: DownloadException? = null
        var attempted = false
        for (transport in orderTransports(transports)) {
            val client = transport.client() ?: continue
            attempted = true
            try {
                return prober.probe(client, url)
            } catch (e: DownloadException) {
                lastError = e
                if (!e.retryable && e.kind != ErrorKind.NETWORK) throw e
            }
        }
        throw lastError ?: DownloadException(
            ErrorKind.NETWORK,
            if (attempted) "بررسی فایل روی هیچ شبکه‌ای موفق نبود." else "هیچ اتصال فعالی موجود نیست.",
            retryable = true,
        )
    }

    private suspend fun downloadSegments(
        request: EngineRequest,
        info: RemoteFileInfo,
        seed: List<Segment>,
        partFile: File,
        listener: DownloadListener,
    ): EngineResult = coroutineScope {
        partFile.parentFile?.mkdirs()
        val state = SegmentState(seed)
        val bytesByTransport = ConcurrentHashMap<TransportType, AtomicLong>()
        val fatal = AtomicReference<DownloadException?>(null)
        val activeCalls = ActiveCalls()
        val lastSnapshot = AtomicReference(seed)
        val groupJob = SupervisorJob(coroutineContext[Job])
        val groupScope = CoroutineScope(coroutineContext + groupJob + Dispatchers.IO)
        var networkLost = false
        var lastEmit = 0L

        guardCancellation(coroutineContext[Job], activeCalls)

        RandomAccessFile(partFile, "rw").use { raf ->
            raf.setLength(info.length)
            val channel = raf.channel
            val workers = mutableMapOf<TransportType, MutableList<Job>>()

            suspend fun buildProgress(speeds: Map<TransportType, Double>): EngineProgress {
                val segments = state.snapshot()
                lastSnapshot.set(segments)
                val downloaded = segments.sumOf { it.downloadedBytes }
                val wifiBytes = bytesByTransport[TransportType.WIFI]?.get() ?: 0L
                val cellularBytes = bytesByTransport[TransportType.CELLULAR]?.get() ?: 0L
                val totalSpeed = speeds.values.sum()
                val remaining = (info.length - downloaded).coerceAtLeast(0L)
                return EngineProgress(
                    totalBytes = info.length,
                    downloadedBytes = downloaded,
                    wifiBytes = wifiBytes,
                    cellularBytes = cellularBytes,
                    wifiSpeedBps = speeds[TransportType.WIFI] ?: 0.0,
                    cellularSpeedBps = speeds[TransportType.CELLULAR] ?: 0.0,
                    totalSpeedBps = totalSpeed,
                    activeTransports = speeds.filterValues { it > 0.0 }.keys,
                    mode = DownloadMode.MULTI_SEGMENT,
                    segmentCount = segments.size,
                    etaSeconds = if (totalSpeed > 1.0) (remaining / totalSpeed).toLong() else null,
                )
            }

            suspend fun runWorker(transport: NetworkTransport) {
                val workerJob = currentCoroutineContext()[Job] ?: return
                while (workerJob.isActive) {
                    if (state.takeRetire(transport.type)) return
                    val work = state.take() ?: return
                    var attempts = 0
                    while (workerJob.isActive) {
                        val client = transport.client()
                        if (client == null) {
                            state.release(work.index)
                            return
                        }
                        try {
                            val current = state.segment(work.index)
                            segmentDownloader.download(
                                client = client,
                                info = info,
                                segment = current,
                                channel = channel,
                                isCancelled = { !workerJob.isActive },
                                onProgress = { index, downloaded, delta ->
                                    state.addProgress(index, downloaded)
                                    bytesByTransport
                                        .computeIfAbsent(transport.type) { AtomicLong() }
                                        .addAndGet(delta.toLong())
                                    speedMeter.add(transport.type, delta)
                                },
                                bufferSize = request.bufferSize,
                                activeCalls = activeCalls,
                            )
                            state.complete(work.index)
                            break
                        } catch (e: IOException) {
                            state.release(work.index)
                            attempts++
                            if (attempts > request.maxRetries) {
                                fatal.compareAndSet(
                                    null,
                                    DownloadException(
                                        ErrorKind.IO,
                                        e.message ?: "خطای ورودی/خروجی هنگام دانلود",
                                        cause = e,
                                    ),
                                )
                                groupJob.cancelChildren()
                                return
                            }
                            delay(250L * attempts)
                            return
                        } catch (e: DownloadException) {
                            state.release(work.index)
                            attempts++
                            val transient = e.retryable || e.kind == ErrorKind.NETWORK
                            if (!transient || attempts > request.maxRetries) {
                                fatal.compareAndSet(null, e)
                                groupJob.cancelChildren()
                                return
                            }
                            delay(250L * attempts)
                            return
                        }
                    }
                }
            }

            val monitor = launch {
                var unavailableSince = 0L
                while (isActive) {
                    val speeds = speedMeter.snapshot()
                    val now = clock()
                    val finished = state.isFinished()
                    if (now - lastEmit >= 500L || finished) {
                        lastEmit = now
                        listener.onProgress(buildProgress(speeds), lastSnapshot.get())
                    }
                    if (fatal.get() != null) break
                    if (finished) break

                    val activeNow = availableTransports(request.mode)
                    if (activeNow.isEmpty()) {
                        if (unavailableSince == 0L) unavailableSince = now
                        if (now - unavailableSince >= 3000L) {
                            networkLost = true
                            break
                        }
                    } else {
                        unavailableSince = 0L
                        val activeTypes = activeNow.map { it.type }.toSet()
                        val desired = if (request.manualShares != null) {
                            allocator.manualDistribution(
                                activeTypes,
                                request.manualShares,
                                request.maxConnections,
                            )
                        } else {
                            allocator.dynamicDistribution(
                                activeTypes,
                                speeds,
                                request.maxConnections,
                            )
                        }
                        for ((type, wanted) in desired) {
                            val transport = activeNow.firstOrNull { it.type == type } ?: continue
                            val list = workers.getOrPut(type) { mutableListOf() }
                            list.removeAll { it.isCompleted }
                            val running = list.size
                            if (running < wanted) {
                                repeat(wanted - running) {
                                    list.add(groupScope.launch { runWorker(transport) })
                                }
                            } else if (running > wanted) {
                                state.requestRetire(type, running - wanted)
                            }
                        }
                    }
                    delay(400L)
                }
            }

            try {
                monitor.join()
            } catch (cancelled: CancellationException) {
                activeCalls.cancelAll()
                groupJob.cancel()
                withContext(NonCancellable) {
                    runCatching {
                        listener.onProgress(
                            buildProgress(speedMeter.snapshot()),
                            lastSnapshot.get(),
                        )
                    }
                }
                throw cancelled
            }

            fatal.get()?.let { error ->
                activeCalls.cancelAll()
                groupJob.cancel()
                withTimeoutOrNull(3_000L) { groupJob.join() }
                val segments = state.snapshot()
                return@use EngineResult.Failed(error, info, segments)
            }
            if (networkLost) {
                activeCalls.cancelAll()
                groupJob.cancel()
                withTimeoutOrNull(3_000L) { groupJob.join() }
                withContext(NonCancellable) {
                    runCatching { listener.onProgress(buildProgress(speedMeter.snapshot()), lastSnapshot.get()) }
                }
                val segments = state.snapshot()
                return@use EngineResult.NetworkLost(
                    info,
                    segments,
                    "اتصال شبکه قطع شد؛ دانلود متوقف شد و با بازگشت شبکه ادامه می‌یابد.",
                )
            }

            activeCalls.cancelAll()
            groupJob.cancel()
            groupJob.join()
            val segments = state.snapshot()
            lastSnapshot.set(segments)
            val allComplete = segments.isNotEmpty() && segments.all { it.isComplete }
            val downloaded = segments.sumOf { it.downloadedBytes }
            val usedCellular = (bytesByTransport[TransportType.CELLULAR]?.get() ?: 0L) > 0L
            when {
                !allComplete || downloaded != info.length -> EngineResult.Failed(
                    DownloadException(
                        ErrorKind.INVALID_PARTIAL,
                        "یکپارچگی قطعات تأیید نشد (دریافت‌شده: $downloaded از ${info.length}).",
                    ),
                    info,
                    segments,
                )

                raf.length() != info.length -> EngineResult.Failed(
                    DownloadException(
                        ErrorKind.INVALID_PARTIAL,
                        "اندازه فایل نهایی با اندازه اعلام‌شده سرور برابر نیست.",
                    ),
                    info,
                    segments,
                )

                else -> {
                    raf.fd.sync()
                    listener.onProgress(buildProgress(emptyMap()), segments)
                    EngineResult.Completed(
                        info = info,
                        file = partFile,
                        segments = segments,
                        usedCellular = usedCellular,
                    )
                }
            }
        }
    }

    private suspend fun downloadSingleStream(
        request: EngineRequest,
        info: RemoteFileInfo,
        partFile: File,
        listener: DownloadListener,
    ): EngineResult = coroutineScope {
        val transports = availableTransports(request.mode)
        if (transports.isEmpty()) {
            return@coroutineScope EngineResult.NetworkLost(
                info,
                emptyList(),
                "هیچ شبکه فعالی برای دانلود در دسترس نیست.",
            )
        }
        partFile.parentFile?.mkdirs()
        var lastError: DownloadException? = null
        val activeCalls = ActiveCalls()
        guardCancellation(coroutineContext[Job], activeCalls)

        for (transport in orderTransports(transports)) {
            val client = transport.client() ?: continue
            val downloaded = AtomicLong(0L)
            val ticker = launch {
                while (isActive) {
                    val current = downloaded.get()
                    val speed = speedMeter.snapshot()[transport.type] ?: 0.0
                    listener.onProgress(
                        EngineProgress(
                            totalBytes = info.length,
                            downloadedBytes = current,
                            wifiBytes = if (transport.type == TransportType.WIFI) current else 0L,
                            cellularBytes = if (transport.type == TransportType.CELLULAR) current else 0L,
                            wifiSpeedBps = if (transport.type == TransportType.WIFI) speed else 0.0,
                            cellularSpeedBps = if (transport.type == TransportType.CELLULAR) speed else 0.0,
                            totalSpeedBps = speed,
                            activeTransports = if (speed > 0.0) setOf(transport.type) else emptySet(),
                            mode = DownloadMode.SINGLE_STREAM,
                            segmentCount = 1,
                            etaSeconds = if (speed > 1.0 && info.length > 0) {
                                ((info.length - current).coerceAtLeast(0L) / speed).toLong()
                            } else {
                                null
                            },
                        ),
                        emptyList(),
                    )
                    delay(500L)
                }
            }
            try {
                withContext(Dispatchers.IO) {
                    RandomAccessFile(partFile, "rw").use { raf ->
                        raf.setLength(0L)
                        singleStreamDownloader.download(
                            client = client,
                            info = info,
                            channel = raf.channel,
                            isCancelled = { !isActive },
                            onProgress = { total, delta ->
                                downloaded.set(total)
                                speedMeter.add(transport.type, delta)
                            },
                            bufferSize = request.bufferSize,
                            activeCalls = activeCalls,
                        )
                        raf.fd.sync()
                    }
                }
                ticker.cancel()
                return@coroutineScope EngineResult.Completed(
                    info = info,
                    file = partFile,
                    segments = emptyList(),
                    usedCellular = transport.type == TransportType.CELLULAR,
                )
            } catch (e: DownloadException) {
                ticker.cancel()
                lastError = e
                if (!(e.retryable || e.kind == ErrorKind.NETWORK)) break
            } catch (e: IOException) {
                ticker.cancel()
                lastError = DownloadException(
                    ErrorKind.IO,
                    e.message ?: "خطای ورودی/خروجی",
                    retryable = true,
                    cause = e,
                )
            }
        }
        EngineResult.Failed(
            lastError ?: DownloadException(ErrorKind.NETWORK, "دانلود تک‌اتصالی ناموفق بود."),
            info,
            emptyList(),
        )
    }

    private fun orderTransports(transports: List<NetworkTransport>): List<NetworkTransport> =
        transports.sortedBy { if (it.type == TransportType.WIFI) 0 else 1 }

    private fun availableTransports(mode: com.dualnet.downloader.model.ConnectionMode): List<NetworkTransport> =
        transportManager.activeTransports(mode).filter { it.client() != null }

    private fun guardCancellation(job: Job?, activeCalls: ActiveCalls) {
        job?.invokeOnCompletion { activeCalls.cancelAll() }
    }
}
