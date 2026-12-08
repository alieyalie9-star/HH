package com.dualnet.downloader.engine

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * Determines real server capabilities by sending `Range: bytes=0-0` instead of trusting
 * `Accept-Ranges`. Only a `206` with a valid `Content-Range` marks the file as range capable.
 */
class RangeProber {

    fun probe(client: OkHttpClient, url: String): RemoteFileInfo {
        val response = execute(client, ranged(url))
        response.use { resp ->
            return when (resp.code) {
                206 -> {
                    val contentRange = ContentRange.parse(resp.header("Content-Range"))
                        ?: throw DownloadException(
                            ErrorKind.INVALID_PARTIAL,
                            "سرور پاسخ ۲۰۶ بدون Content-Range معتبر برگرداند.",
                        )
                    if (contentRange.start != 0L) {
                        throw DownloadException(
                            ErrorKind.INVALID_PARTIAL,
                            "Content-Range با درخواست بازه هم‌خوان نیست.",
                        )
                    }
                    val total = contentRange.total ?: throw DownloadException(
                        ErrorKind.INVALID_PARTIAL,
                        "طول کل فایل در Content-Range مشخص نیست.",
                    )
                    buildInfo(resp, url, total, rangeSupported = total > 0L)
                }

                200 -> {
                    // Server ignored Range: no multi-segment download is possible.
                    val length = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    buildInfo(resp, url, length, rangeSupported = false)
                }

                416 -> {
                    val contentRange = ContentRange.parse(resp.header("Content-Range"))
                    val total = contentRange?.total
                    if (total != null) {
                        buildInfo(resp, url, total, rangeSupported = total > 0L)
                    } else {
                        throw DownloadException(
                            ErrorKind.HTTP,
                            "سرور درخواست بازه را رد کرد (416) و اندازه فایل را اعلام نکرد.",
                            httpCode = 416,
                        )
                    }
                }

                405, 501 -> probeWithHead(client, url)

                else -> throw DownloadException(
                    ErrorKind.HTTP,
                    "پاسخ غیرمنتظره سرور: HTTP ${resp.code}",
                    httpCode = resp.code,
                    retryable = resp.code >= 500 || resp.code == 429,
                )
            }
        }
    }

    private fun ranged(url: String): Request = Request.Builder()
        .url(url)
        .header("Accept-Encoding", "identity")
        .header("Range", "bytes=0-0")
        .header("User-Agent", USER_AGENT)
        .get()
        .build()

    private fun probeWithHead(client: OkHttpClient, url: String): RemoteFileInfo {
        val request = Request.Builder()
            .url(url)
            .header("Accept-Encoding", "identity")
            .header("User-Agent", USER_AGENT)
            .head()
            .build()
        execute(client, request).use { resp ->
            if (!resp.isSuccessful) {
                throw DownloadException(
                    ErrorKind.HTTP,
                    "سرور متادیتای فایل را برنگرداند: HTTP ${resp.code}",
                    httpCode = resp.code,
                    retryable = resp.code >= 500 || resp.code == 429,
                )
            }
            val length = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val advertised = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
            return buildInfo(
                resp,
                url,
                length,
                // Tentative: the engine still verifies every range request and falls back on HTTP 200.
                rangeSupported = advertised && length > 0L,
            )
        }
    }

    private fun execute(client: OkHttpClient, request: Request): Response {
        try {
            return client.newCall(request).execute()
        } catch (e: IOException) {
            throw DownloadException(
                ErrorKind.NETWORK,
                e.message ?: "خطای شبکه هنگام بررسی فایل",
                retryable = true,
                cause = e,
            )
        }
    }

    private fun buildInfo(
        resp: Response,
        url: String,
        length: Long,
        rangeSupported: Boolean,
    ): RemoteFileInfo {
        val finalUrl = resp.request.url.toString()
        return RemoteFileInfo(
            url = url,
            finalUrl = finalUrl,
            length = length,
            rangeSupported = rangeSupported,
            etag = resp.header("ETag")?.takeIf { it.isNotBlank() },
            lastModified = resp.header("Last-Modified")?.takeIf { it.isNotBlank() },
            contentType = resp.header("Content-Type")?.takeIf { it.isNotBlank() },
            fileName = FileNames.resolve(resp.header("Content-Disposition"), finalUrl),
            acceptRanges = resp.header("Accept-Ranges"),
        )
    }
}
