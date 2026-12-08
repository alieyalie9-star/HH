package com.dualnet.downloader.engine

import com.dualnet.downloader.support.Payloads
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class RangeProberTest {

    private lateinit var server: MockWebServer
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()
    private val prober = RangeProber()

    @Before
    fun setUp() {
        server = MockWebServer()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `206 with content range means ranges are supported`() {
        val payload = Payloads.random(4096)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/${payload.size}")
                .setHeader("ETag", "\"abc\"")
                .setHeader("Last-Modified", "Mon, 01 Jan 2024 00:00:00 GMT")
                .setHeader("Content-Disposition", "attachment; filename=\"dl.zip\"")
                .setBody(Buffer().write(payload, 0, 1))
        }
        server.start()

        val info = prober.probe(client, server.url("/file.zip").toString())

        assertTrue(info.rangeSupported)
        assertEquals(payload.size.toLong(), info.length)
        assertEquals("\"abc\"", info.etag)
        assertEquals("dl.zip", info.fileName)
        assertEquals("bytes=0-0", server.takeRequest().getHeader("Range"))
    }

    @Test
    fun `200 response means the server ignored the range request`() {
        val payload = Payloads.random(2048)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Accept-Ranges", "bytes")
                .setBody(Buffer().write(payload)),
        )
        server.start()

        val info = prober.probe(client, server.url("/plain.bin").toString())

        assertFalse(info.rangeSupported)
        assertEquals(payload.size.toLong(), info.length)
        assertEquals("plain.bin", info.fileName)
    }

    @Test
    fun `416 with total size reports an empty or unsupported range file`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(416)
                .setHeader("Content-Range", "bytes */0"),
        )
        server.start()

        val info = prober.probe(client, server.url("/empty.bin").toString())

        assertEquals(0L, info.length)
        assertFalse(info.rangeSupported)
    }

    @Test
    fun `416 without a total size fails with an http error`() {
        server.enqueue(MockResponse().setResponseCode(416))
        server.start()

        val error = runCatching { prober.probe(client, server.url("/x").toString()) }
            .exceptionOrNull() as DownloadException
        assertEquals(ErrorKind.HTTP, error.kind)
    }

    @Test
    fun `invalid 206 without content range is rejected`() {
        server.enqueue(MockResponse().setResponseCode(206).setBody("bad"))
        server.start()

        val error = runCatching { prober.probe(client, server.url("/x").toString()) }
            .exceptionOrNull() as DownloadException
        assertEquals(ErrorKind.INVALID_PARTIAL, error.kind)
    }

    @Test
    fun `head fallback is used when the server rejects ranged GET`() {
        val payload = Payloads.random(1024)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return if (request.method == "HEAD") {
                    MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Length", payload.size.toString())
                        .setHeader("Accept-Ranges", "bytes")
                } else {
                    MockResponse().setResponseCode(405)
                }
            }
        }
        server.start()

        val info = prober.probe(client, server.url("/head.bin").toString())

        assertTrue(info.rangeSupported)
        assertEquals(payload.size.toLong(), info.length)
    }
}
