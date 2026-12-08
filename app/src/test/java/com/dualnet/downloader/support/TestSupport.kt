package com.dualnet.downloader.support

import com.dualnet.downloader.engine.DownloadListener
import com.dualnet.downloader.engine.EngineProgress
import com.dualnet.downloader.engine.PartFileStore
import com.dualnet.downloader.engine.RemoteFileInfo
import com.dualnet.downloader.engine.Segment
import com.dualnet.downloader.model.ConnectionMode
import com.dualnet.downloader.model.TransportType
import com.dualnet.downloader.net.NetworkStatus
import com.dualnet.downloader.net.NetworkTransport
import com.dualnet.downloader.net.TransportManager
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/** Transport whose availability can be toggled at runtime. */
class FakeTransport(
    override val type: TransportType,
    private val client: OkHttpClient,
    @Volatile var available: Boolean = true,
) : NetworkTransport {
    override fun isAvailable(): Boolean = available

    override fun client(): OkHttpClient? = if (available) client else null
}

class FakeTransportManager(vararg initial: FakeTransport) : TransportManager {
    val wifi = initial.firstOrNull { it.type == TransportType.WIFI }
    val cellular = initial.firstOrNull { it.type == TransportType.CELLULAR }
    private val all = initial.toList()

    @Volatile
    var prepared = false
        private set

    override fun activeTransports(mode: ConnectionMode): List<NetworkTransport> = all.filter {
        when (it.type) {
            TransportType.WIFI -> it.available
            TransportType.CELLULAR -> mode.usesCellular && it.available
        }
    }

    override fun status(): NetworkStatus = NetworkStatus(
        wifiAvailable = wifi?.available == true,
        cellularAvailable = cellular?.available == true,
        cellularRequestable = cellular != null,
        hasSim = cellular != null,
        simultaneousActive = wifi?.available == true && cellular?.available == true,
    )

    override suspend fun prepare(mode: ConnectionMode) {
        prepared = true
    }

    override fun releaseOptionalNetworks() = Unit
}

class TempPartStore(private val directory: File) : PartFileStore {
    override fun partFile(downloadId: Long): File {
        directory.mkdirs()
        return File(directory, "download_$downloadId.part")
    }

    override fun deletePart(downloadId: Long): Boolean = partFile(downloadId).delete()
}

class RecordingListener : DownloadListener {
    val progressEvents = CopyOnWriteArrayList<EngineProgress>()
    val events = CopyOnWriteArrayList<String>()
    val segments = AtomicReference<List<Segment>>(emptyList())

    @Volatile
    var info: RemoteFileInfo? = null

    @Volatile
    var progressHook: ((EngineProgress) -> Unit)? = null

    override fun onInfo(info: RemoteFileInfo) {
        this.info = info
    }

    override fun onProgress(progress: EngineProgress, segments: List<Segment>) {
        progressEvents.add(progress)
        this.segments.set(segments)
        progressHook?.invoke(progress)
    }

    override fun onEvent(message: String) {
        events.add(message)
    }
}

object Payloads {
    fun random(size: Int, seed: Long = 42L): ByteArray {
        val random = Random(seed)
        return ByteArray(size).also { random.nextBytes(it) }
    }
}

/** Serves a byte array with real HTTP range support and tracks request concurrency. */
class RangeServer(
    @Volatile var payload: ByteArray,
    @Volatile var etag: String? = "\"v1\"",
    @Volatile var honorRange: Boolean = true,
    @Volatile var failDataRequests: Int = 0,
    private val responseDelayMs: Long = 0L,
) : Dispatcher() {

    val inFlight = AtomicInteger()
    val maxInFlight = AtomicInteger()
    val rangeRequests = AtomicInteger()
    val totalRequests = AtomicInteger()

    override fun dispatch(request: RecordedRequest): MockResponse {
        totalRequests.incrementAndGet()
        val current = inFlight.incrementAndGet()
        maxInFlight.updateAndGet { maxOf(it, current) }
        try {
            if (responseDelayMs > 0L) Thread.sleep(responseDelayMs)
            val rangeHeader = request.getHeader("Range")
            if (rangeHeader == null) {
                return fullResponse(null)
            }
            if (!honorRange) {
                return fullResponse(null)
            }
            if (request.getHeader("If-Range") != null && etag != null &&
                request.getHeader("If-Range") != etag
            ) {
                return fullResponse(null)
            }
            val parsed = parseRange(rangeHeader, payload.size)
                ?: return MockResponse().setResponseCode(416)
                    .setHeader("Content-Range", "bytes */${payload.size}")
            val (start, end) = parsed
            if (failDataRequests > 0 && !(start == 0 && end == 0)) {
                failDataRequests--
                return MockResponse().setResponseCode(503).setBody("busy")
            }
            rangeRequests.incrementAndGet()
            if (start >= payload.size) {
                return MockResponse().setResponseCode(416)
                    .setHeader("Content-Range", "bytes */${payload.size}")
            }
            val clippedEnd = end.coerceAtMost(payload.size - 1)
            if (clippedEnd < start) {
                return MockResponse().setResponseCode(416)
                    .setHeader("Content-Range", "bytes */${payload.size}")
            }
            return partialResponse(start, clippedEnd)
        } finally {
            inFlight.decrementAndGet()
        }
    }

    fun partialResponse(start: Int, end: Int, overrideEtag: String? = null): MockResponse {
        val body = Buffer().write(payload, start, end - start + 1)
        val response = MockResponse()
            .setResponseCode(206)
            .setHeader("Content-Range", "bytes $start-$end/${payload.size}")
            .setHeader("Accept-Ranges", "bytes")
            .setHeader("Content-Type", "application/octet-stream")
            .setHeader("Content-Disposition", "attachment; filename=\"test-file.bin\"")
            .setBody(body)
        val tag = overrideEtag ?: etag
        if (tag != null) response.setHeader("ETag", tag)
        return response
    }

    fun fullResponse(bodyOverride: ByteArray?) = MockResponse()
        .setResponseCode(200)
        .setHeader("Accept-Ranges", if (honorRange) "bytes" else "none")
        .setHeader("Content-Type", "application/octet-stream")
        .setHeader("Content-Disposition", "attachment; filename=\"test-file.bin\"")
        .apply { etag?.let { setHeader("ETag", it) } }
        .setBody(Buffer().write(bodyOverride ?: payload))

    companion object {
        fun parseRange(header: String, size: Int): Pair<Int, Int>? {
            val match = Regex("""bytes=(\d+)-(\d*)""").find(header) ?: return null
            val start = match.groupValues[1].toIntOrNull() ?: return null
            val end = match.groupValues[2].ifEmpty { (size - 1).toString() }.toIntOrNull() ?: return null
            return start to end
        }
    }
}

/** Probe says ranges are supported, but later range requests get the whole file back (HTTP 200). */
class RangeIgnoredAfterProbeServer(@Volatile var payload: ByteArray, @Volatile var etag: String = "\"v1\"") :
    Dispatcher() {
    private val requests = AtomicInteger()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val index = requests.incrementAndGet()
        val range = request.getHeader("Range")
        if (index == 1 && range != null) {
            return rangeResponse(range)
        }
        return MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/octet-stream")
            .setHeader("ETag", etag)
            .setBody(Buffer().write(payload))
    }

    private fun rangeResponse(range: String): MockResponse {
        val parsed = RangeServer.parseRange(range, payload.size) ?: return MockResponse().setResponseCode(400)
        val (start, end) = parsed
        return MockResponse()
            .setResponseCode(206)
            .setHeader("Content-Range", "bytes $start-$end/${payload.size}")
            .setHeader("Accept-Ranges", "bytes")
            .setHeader("ETag", etag)
            .setBody(Buffer().write(payload, start, end - start + 1))
    }
}

/** Advertises range support, then returns a partial response with a wrong offset. */
class InvalidPartialServer(@Volatile var payload: ByteArray) : Dispatcher() {
    private val requests = AtomicInteger()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val index = requests.incrementAndGet()
        val range = request.getHeader("Range") ?: return full()
        val parsed = RangeServer.parseRange(range, payload.size) ?: return MockResponse().setResponseCode(400)
        val (start, end) = parsed
        if (index == 1) {
            // Correct probe response.
            return MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes $start-$end/${payload.size}")
                .setBody(Buffer().write(payload, start, end - start + 1))
        }
        val shifted = (start + 1).coerceAtMost(payload.size - 1)
        val shiftedEnd = (end + 1).coerceAtMost(payload.size - 1)
        return MockResponse()
            .setResponseCode(206)
            .setHeader("Content-Range", "bytes $shifted-$shiftedEnd/${payload.size}")
            .setBody(Buffer().write(payload, shifted, shiftedEnd - shifted + 1))
    }

    private fun full() = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/octet-stream")
        .setBody(Buffer().write(payload))
}
