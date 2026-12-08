package com.dualnet.downloader.engine

import com.dualnet.downloader.support.Payloads
import com.dualnet.downloader.support.RangeServer
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class SegmentDownloaderTest {

    private lateinit var server: MockWebServer
    private lateinit var tempDir: File
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()
    private val downloader = SegmentDownloader(defaultBufferSize = 8192)

    @Before
    fun setUp() {
        server = MockWebServer()
        tempDir = Files.createTempDirectory("segment-test").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    private fun info(url: String, length: Long, etag: String? = null): RemoteFileInfo =
        RemoteFileInfo(
            url = url,
            finalUrl = url,
            length = length,
            rangeSupported = true,
            etag = etag,
            lastModified = null,
            contentType = "application/octet-stream",
            fileName = "file.bin",
        )

    @Test
    fun `writes the exact bytes at the requested offset`() {
        val payload = Payloads.random(20_000)
        server.dispatcher = RangeServer(payload)
        server.start()
        val url = server.url("/file.bin").toString()
        val file = File(tempDir, "out.bin")
        val segment = Segment(index = 0, start = 1_000, endExclusive = 6_000)
        var progressTotal = 0L

        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(payload.size.toLong())
            val result = downloader.download(
                client = client,
                info = info(url, payload.size.toLong()),
                segment = segment,
                channel = raf.channel,
                isCancelled = { false },
                onProgress = { _, downloaded, _ -> progressTotal = downloaded },
            )
            assertEquals(5_000L, result.downloadedBytes)
        }

        assertEquals(5_000L, progressTotal)
        val written = file.readBytes()
        assertArrayEquals(payload.copyOfRange(1_000, 6_000), written.copyOfRange(1_000, 6_000))
        assertEquals("bytes=1000-5999", server.takeRequest().getHeader("Range"))
    }

    @Test
    fun `server ignoring range produces RANGE_UNSUPPORTED`() {
        val payload = Payloads.random(4_000)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(200).setBody(Buffer().write(payload))
        }
        server.start()
        val error = runCatching {
            RandomAccessFile(File(tempDir, "a.bin"), "rw").use { raf ->
                raf.setLength(4_000L)
                downloader.download(
                    client = client,
                    info = info(server.url("/x").toString(), 4_000L),
                    segment = Segment(0, 0, 4_000),
                    channel = raf.channel,
                    isCancelled = { false },
                    onProgress = { _, _, _ -> },
                )
            }
        }.exceptionOrNull() as DownloadException
        assertEquals(ErrorKind.RANGE_UNSUPPORTED, error.kind)
    }

    @Test
    fun `If-Range rejection is treated as a changed remote file`() {
        val payload = Payloads.random(4_000)
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        server.start()
        val error = runCatching {
            RandomAccessFile(File(tempDir, "b.bin"), "rw").use { raf ->
                raf.setLength(4_000L)
                downloader.download(
                    client = client,
                    info = info(server.url("/x").toString(), 4_000L, etag = "\"v1\""),
                    segment = Segment(0, 0, 4_000),
                    channel = raf.channel,
                    isCancelled = { false },
                    onProgress = { _, _, _ -> },
                )
            }
        }.exceptionOrNull() as DownloadException
        assertEquals(ErrorKind.REMOTE_CHANGED, error.kind)
    }

    @Test
    fun `mismatched content range is rejected as an invalid partial response`() {
        val payload = Payloads.random(8_000)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 100-999/${payload.size}")
                    .setBody(Buffer().write(payload, 100, 900))
        }
        server.start()
        val error = runCatching {
            RandomAccessFile(File(tempDir, "c.bin"), "rw").use { raf ->
                raf.setLength(8_000L)
                downloader.download(
                    client = client,
                    info = info(server.url("/x").toString(), 8_000L),
                    segment = Segment(0, 0, 4_000),
                    channel = raf.channel,
                    isCancelled = { false },
                    onProgress = { _, _, _ -> },
                )
            }
        }.exceptionOrNull() as DownloadException
        assertEquals(ErrorKind.INVALID_PARTIAL, error.kind)
    }

    @Test
    fun `truncated body is rejected`() {
        val payload = Payloads.random(8_000)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-3999/${payload.size}")
                    .setBody(Buffer().write(payload, 0, 100))
        }
        server.start()
        val error = runCatching {
            RandomAccessFile(File(tempDir, "d.bin"), "rw").use { raf ->
                raf.setLength(8_000L)
                downloader.download(
                    client = client,
                    info = info(server.url("/x").toString(), 8_000L),
                    segment = Segment(0, 0, 4_000),
                    channel = raf.channel,
                    isCancelled = { false },
                    onProgress = { _, _, _ -> },
                )
            }
        }.exceptionOrNull() as DownloadException
        assertEquals(ErrorKind.INVALID_PARTIAL, error.kind)
    }

    @Test
    fun `etag change inside a 206 response is detected`() {
        val payload = Payloads.random(4_000)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-3999/${payload.size}")
                .setHeader("ETag", "\"v2\"")
                .setBody(Buffer().write(payload)),
        )
        server.start()
        val error = runCatching {
            RandomAccessFile(File(tempDir, "e.bin"), "rw").use { raf ->
                raf.setLength(4_000L)
                downloader.download(
                    client = client,
                    info = info(server.url("/x").toString(), 4_000L, etag = "\"v1\""),
                    segment = Segment(0, 0, 4_000),
                    channel = raf.channel,
                    isCancelled = { false },
                    onProgress = { _, _, _ -> },
                )
            }
        }.exceptionOrNull() as DownloadException
        assertEquals(ErrorKind.REMOTE_CHANGED, error.kind)
    }

    @Test
    fun `416 is treated as a changed remote file`() {
        server.enqueue(
            MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */1000"),
        )
        server.start()
        val error = runCatching {
            RandomAccessFile(File(tempDir, "f.bin"), "rw").use { raf ->
                raf.setLength(4_000L)
                downloader.download(
                    client = client,
                    info = info(server.url("/x").toString(), 4_000L),
                    segment = Segment(0, 1_000, 2_000),
                    channel = raf.channel,
                    isCancelled = { false },
                    onProgress = { _, _, _ -> },
                )
            }
        }.exceptionOrNull() as DownloadException
        assertEquals(ErrorKind.REMOTE_CHANGED, error.kind)
    }

    @Test
    fun `server errors are marked retryable`() {
        server.enqueue(MockResponse().setResponseCode(503))
        server.start()
        val error = runCatching {
            RandomAccessFile(File(tempDir, "g.bin"), "rw").use { raf ->
                raf.setLength(4_000L)
                downloader.download(
                    client = client,
                    info = info(server.url("/x").toString(), 4_000L),
                    segment = Segment(0, 0, 4_000),
                    channel = raf.channel,
                    isCancelled = { false },
                    onProgress = { _, _, _ -> },
                )
            }
        }.exceptionOrNull() as DownloadException
        assertEquals(ErrorKind.HTTP, error.kind)
        assertEquals(503, error.httpCode)
        assertEquals(true, error.retryable)
    }
}
