package com.dualnet.downloader.engine

import com.dualnet.downloader.model.ConnectionMode
import com.dualnet.downloader.model.TransportType
import com.dualnet.downloader.support.FakeTransport
import com.dualnet.downloader.support.FakeTransportManager
import com.dualnet.downloader.support.InvalidPartialServer
import com.dualnet.downloader.support.Payloads
import com.dualnet.downloader.support.RangeIgnoredAfterProbeServer
import com.dualnet.downloader.support.RangeServer
import com.dualnet.downloader.support.RecordingListener
import com.dualnet.downloader.support.TempPartStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class DownloadEngineTest {

    private lateinit var server: MockWebServer
    private lateinit var tempDir: File
    private lateinit var store: TempPartStore

    private val wifiClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val cellularClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    @Before
    fun setUp() {
        server = MockWebServer()
        tempDir = Files.createTempDirectory("engine-test").toFile()
        store = TempPartStore(tempDir)
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
        tempDir.deleteRecursively()
    }

    private fun engine(manager: FakeTransportManager): DownloadEngine =
        DownloadEngine(transportManager = manager, partFileStore = store)

    private fun request(
        url: String,
        downloadId: Long = 1L,
        mode: ConnectionMode = ConnectionMode.WIFI_ONLY,
        segments: List<Segment> = emptyList(),
        expectedEtag: String? = null,
        expectedLength: Long = -1L,
        maxConnections: Int = 6,
        maxSegments: Int = 32,
        minSegmentBytes: Long = 64L * 1024L,
    ): EngineRequest = EngineRequest(
        downloadId = downloadId,
        url = url,
        mode = mode,
        maxConnections = maxConnections,
        segments = segments,
        expectedEtag = expectedEtag,
        expectedLength = expectedLength,
        maxRetries = 3,
        bufferSize = 16 * 1024,
        minSegmentBytes = minSegmentBytes,
        maxSegments = maxSegments,
    )

    @Test
    fun `downloads a file correctly over a single transport`() = runBlocking {
        val payload = Payloads.random(400_000, seed = 1)
        server.dispatcher = RangeServer(payload)
        server.start()

        val manager = FakeTransportManager(FakeTransport(TransportType.WIFI, wifiClient))
        val listener = RecordingListener()
        val result = engine(manager).run(
            request(server.url("/file.bin").toString()),
            listener,
        )

        assertTrue("expected completion, got $result", result is EngineResult.Completed)
        val completed = result as EngineResult.Completed
        assertArrayEquals(payload, completed.file.readBytes())
        assertEquals(payload.size.toLong(), completed.info.length)
        assertTrue(completed.info.rangeSupported)
        assertFalse(completed.usedCellular)
        assertEquals("test-file.bin", listener.info?.fileName)
    }

    @Test
    fun `uses both transports at the same time and respects the connection budget`() = runBlocking {
        val payload = Payloads.random(2_000_000, seed = 2)
        val dispatcher = RangeServer(payload, responseDelayMs = 8L)
        server.dispatcher = dispatcher
        server.start()

        val manager = FakeTransportManager(
            FakeTransport(TransportType.WIFI, wifiClient),
            FakeTransport(TransportType.CELLULAR, cellularClient),
        )
        val listener = RecordingListener()
        val result = engine(manager).run(
            request(
                url = server.url("/big.bin").toString(),
                mode = ConnectionMode.WIFI_CELLULAR,
                maxConnections = 6,
            ),
            listener,
        )

        assertTrue("expected completion, got $result", result is EngineResult.Completed)
        val completed = result as EngineResult.Completed
        assertArrayEquals(payload, completed.file.readBytes())
        assertTrue("cellular data should have been used", completed.usedCellular)
        assertTrue("expected concurrent requests, max was ${dispatcher.maxInFlight.get()}", dispatcher.maxInFlight.get() >= 2)
        assertTrue(
            "connection budget exceeded: ${dispatcher.maxInFlight.get()}",
            dispatcher.maxInFlight.get() <= 6,
        )
        val bothUsed = listener.progressEvents.any { it.wifiBytes > 0L && it.cellularBytes > 0L }
        assertTrue("both transports should report transferred bytes", bothUsed)
        val segmented = listener.progressEvents.any { it.segmentCount > 1 }
        assertTrue("expected multi-segment progress", segmented)
    }

    @Test
    fun `falls back to a single stream when the server does not support ranges`() = runBlocking {
        val payload = Payloads.random(300_000, seed = 3)
        server.dispatcher = RangeServer(payload, honorRange = false)
        server.start()

        val manager = FakeTransportManager(FakeTransport(TransportType.WIFI, wifiClient))
        val listener = RecordingListener()
        val result = engine(manager).run(
            request(server.url("/no-range.bin").toString()),
            listener,
        )

        assertTrue("expected completion, got $result", result is EngineResult.Completed)
        assertArrayEquals(payload, (result as EngineResult.Completed).file.readBytes())
        assertFalse(result.info.rangeSupported)
        assertTrue(listener.progressEvents.any { it.mode == DownloadMode.SINGLE_STREAM })
        assertFalse(listener.progressEvents.any { it.mode == DownloadMode.MULTI_SEGMENT })
    }

    @Test
    fun `falls back safely when the server ignores ranges after advertising them`() = runBlocking {
        val payload = Payloads.random(500_000, seed = 4)
        server.dispatcher = RangeIgnoredAfterProbeServer(payload)
        server.start()

        val manager = FakeTransportManager(FakeTransport(TransportType.WIFI, wifiClient))
        val listener = RecordingListener()
        val result = engine(manager).run(
            request(server.url("/liar.bin").toString()),
            listener,
        )

        assertTrue("expected completion, got $result", result is EngineResult.Completed)
        assertArrayEquals(
            "a full 200 body must never be appended into a partial file",
            payload,
            (result as EngineResult.Completed).file.readBytes(),
        )
        assertTrue("a safe fallback must be reported to the user", listener.events.isNotEmpty())
        assertTrue(listener.progressEvents.any { it.mode == DownloadMode.SINGLE_STREAM })
    }

    @Test
    fun `fails on an invalid partial response instead of corrupting the file`() = runBlocking {
        val payload = Payloads.random(600_000, seed = 5)
        server.dispatcher = InvalidPartialServer(payload)
        server.start()

        val manager = FakeTransportManager(FakeTransport(TransportType.WIFI, wifiClient))
        val result = engine(manager).run(
            request(server.url("/bad-partial.bin").toString()),
            RecordingListener(),
        )

        assertTrue("expected failure, got $result", result is EngineResult.Failed)
        assertEquals(ErrorKind.INVALID_PARTIAL, (result as EngineResult.Failed).error.kind)
    }

    @Test
    fun `retries temporary server errors`() = runBlocking {
        val payload = Payloads.random(400_000, seed = 6)
        val dispatcher = RangeServer(payload, failDataRequests = 1)
        server.dispatcher = dispatcher
        server.start()

        val manager = FakeTransportManager(FakeTransport(TransportType.WIFI, wifiClient))
        val result = engine(manager).run(
            request(server.url("/retry.bin").toString()),
            RecordingListener(),
        )

        assertTrue("expected completion after retry, got $result", result is EngineResult.Completed)
        assertArrayEquals(payload, (result as EngineResult.Completed).file.readBytes())
    }

    @Test
    fun `resumes an interrupted download from persisted segments`() = runBlocking {
        val payload = Payloads.random(1_200_000, seed = 7)
        val dispatcher = RangeServer(payload, responseDelayMs = 5L)
        server.dispatcher = dispatcher
        server.start()
        val url = server.url("/resume.bin").toString()

        val manager = FakeTransportManager(FakeTransport(TransportType.WIFI, wifiClient))
        val firstListener = RecordingListener()
        var cancelled = false
        firstListener.progressHook = { progress ->
            if (!cancelled && progress.downloadedBytes > payload.size / 4) {
                cancelled = true
                throw CancellationException("pause")
            }
        }
        runCatching { engine(manager).run(request(url), firstListener) }
        val segments = firstListener.segments.get()
        assertTrue("expected partial progress", segments.any { it.downloadedBytes > 0L })

        val secondListener = RecordingListener()
        val result = engine(manager).run(
            request(url, segments = segments, expectedLength = payload.size.toLong()),
            secondListener,
        )

        assertTrue("expected resumed completion, got $result", result is EngineResult.Completed)
        val completed = result as EngineResult.Completed
        assertArrayEquals(payload, completed.file.readBytes())
        assertEquals(payload.size.toLong(), completed.segments.sumOf { it.downloadedBytes })
    }

    @Test
    fun `restarts cleanly when the remote file changed between attempts`() = runBlocking {
        val payloadA = Payloads.random(800_000, seed = 8)
        val payloadB = Payloads.random(800_000, seed = 99)
        val dispatcher = RangeServer(payloadA, etag = "\"v1\"", responseDelayMs = 5L)
        server.dispatcher = dispatcher
        server.start()
        val url = server.url("/changing.bin").toString()

        val manager = FakeTransportManager(FakeTransport(TransportType.WIFI, wifiClient))
        val firstListener = RecordingListener()
        var cancelled = false
        firstListener.progressHook = { progress ->
            if (!cancelled && progress.downloadedBytes > payloadA.size / 4) {
                cancelled = true
                throw CancellationException("pause")
            }
        }
        runCatching { engine(manager).run(request(url), firstListener) }
        val segments = firstListener.segments.get()
        assertTrue(segments.any { it.downloadedBytes > 0L })

        dispatcher.payload = payloadB
        dispatcher.etag = "\"v2\""

        val secondListener = RecordingListener()
        val result = engine(manager).run(
            request(
                url,
                segments = segments,
                expectedEtag = "\"v1\"",
                expectedLength = payloadA.size.toLong(),
            ),
            secondListener,
        )

        assertTrue("expected restart and completion, got $result", result is EngineResult.Completed)
        assertArrayEquals(
            "bytes from the old and new file version must never be mixed",
            payloadB,
            (result as EngineResult.Completed).file.readBytes(),
        )
        assertTrue(secondListener.events.any { it.contains("از ابتدا") })
    }

    @Test
    fun `pauses when all networks disappear and resumes when they return`() = runBlocking {
        val payload = Payloads.random(2_000_000, seed = 9)
        val dispatcher = RangeServer(payload, responseDelayMs = 150L)
        server.dispatcher = dispatcher
        server.start()
        val url = server.url("/network-loss.bin").toString()

        val wifi = FakeTransport(TransportType.WIFI, wifiClient)
        val manager = FakeTransportManager(wifi)
        val listener = RecordingListener()
        var disconnected = false
        listener.progressHook = { progress ->
            if (!disconnected && progress.downloadedBytes > 0L) {
                disconnected = true
                wifi.available = false
            }
        }

        val result = engine(manager).run(
            request(url, maxConnections = 2, maxSegments = 16),
            listener,
        )

        assertTrue("expected network loss, got $result", result is EngineResult.NetworkLost)
        val partial = (result as EngineResult.NetworkLost).segments
        assertTrue(partial.isNotEmpty())
        assertTrue(partial.any { it.downloadedBytes > 0L })

        wifi.available = true
        val resumeListener = RecordingListener()
        val resumed = engine(manager).run(
            request(url, segments = partial, expectedLength = payload.size.toLong()),
            resumeListener,
        )
        assertTrue("expected completion after reconnect, got $resumed", resumed is EngineResult.Completed)
        assertArrayEquals(payload, (resumed as EngineResult.Completed).file.readBytes())
    }

    @Test
    fun `wifi-only mode never uses cellular even when requested`() = runBlocking {
        val payload = Payloads.random(250_000, seed = 10)
        val dispatcher = RangeServer(payload)
        server.dispatcher = dispatcher
        server.start()

        val wifi = FakeTransport(TransportType.WIFI, wifiClient)
        val cellular = FakeTransport(TransportType.CELLULAR, cellularClient)
        val manager = FakeTransportManager(wifi, cellular)
        val result = engine(manager).run(
            request(server.url("/wifi-only.bin").toString(), mode = ConnectionMode.WIFI_ONLY),
            RecordingListener(),
        )

        assertTrue(result is EngineResult.Completed)
        assertFalse((result as EngineResult.Completed).usedCellular)
        assertEquals(payload.size.toLong(), result.segments.sumOf { it.downloadedBytes })
    }

    @Test
    fun `dual mode falls back to wifi when cellular is unavailable`() = runBlocking {
        val payload = Payloads.random(250_000, seed = 11)
        server.dispatcher = RangeServer(payload)
        server.start()

        val manager = FakeTransportManager(FakeTransport(TransportType.WIFI, wifiClient))
        val result = engine(manager).run(
            request(server.url("/fallback.bin").toString(), mode = ConnectionMode.WIFI_CELLULAR),
            RecordingListener(),
        )

        assertTrue(result is EngineResult.Completed)
        assertFalse((result as EngineResult.Completed).usedCellular)
    }

    @Test
    fun `dual mode can download over cellular alone`() = runBlocking {
        val payload = Payloads.random(250_000, seed = 12)
        server.dispatcher = RangeServer(payload)
        server.start()

        val cellular = FakeTransport(TransportType.CELLULAR, cellularClient)
        val manager = FakeTransportManager(FakeTransport(TransportType.WIFI, wifiClient, available = false), cellular)
        val result = engine(manager).run(
            request(server.url("/cellular.bin").toString(), mode = ConnectionMode.WIFI_CELLULAR),
            RecordingListener(),
        )

        assertTrue(result is EngineResult.Completed)
        assertTrue((result as EngineResult.Completed).usedCellular)
        assertArrayEquals(payload, result.file.readBytes())
    }
}
