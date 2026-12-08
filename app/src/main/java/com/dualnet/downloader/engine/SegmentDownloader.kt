package com.dualnet.downloader.engine

import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Thrown when the caller cancelled the operation while streaming a response. */
class OperationCancelledException : CancellationException("download cancelled")

/**
 * Downloads exactly one [Segment] over a single transport.
 *
 * Every response is validated before a single byte is written:
 * - only `206 Partial Content` is accepted,
 * - `Content-Range` must start at the requested offset and match the probed file length,
 * - the returned range must be exactly the requested range (no larger, no smaller),
 * - `ETag` / `Last-Modified` must still match the probed metadata,
 * - a short body is rejected as an invalid partial response.
 *
 * Because each segment writes to its own offset region through positional
 * [FileChannel.write], concurrent segment downloads never overwrite each other.
 */
class SegmentDownloader(private val defaultBufferSize: Int = 64 * 1024) {

    fun download(
        client: OkHttpClient,
        info: RemoteFileInfo,
        segment: Segment,
        channel: FileChannel,
        isCancelled: () -> Boolean,
        onProgress: (segmentIndex: Int, downloadedBytes: Long, deltaBytes: Int) -> Unit,
        bufferSize: Int = defaultBufferSize,
        activeCalls: ActiveCalls? = null,
    ): Segment {
        if (segment.remaining <= 0L) return segment

        val requestStart = segment.nextStart
        val requestEnd = segment.endExclusive - 1L
        if (requestStart < 0L || requestEnd < requestStart) {
            throw DownloadException(ErrorKind.INVALID_PARTIAL, "بازه قطعه نامعتبر است.")
        }
        val ifRange = info.etag ?: info.lastModified
        val builder = Request.Builder()
            .url(info.finalUrl)
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=$requestStart-$requestEnd")
            .header("User-Agent", USER_AGENT)
            .get()
        if (ifRange != null) builder.header("If-Range", ifRange)

        val request = builder.build()
        val response = try {
            if (activeCalls != null) {
                activeCalls.execute(client, request)
            } else {
                client.newCall(request).execute()
            }
        } catch (e: IOException) {
            throw DownloadException(
                ErrorKind.NETWORK,
                e.message ?: "قطعی ارتباط هنگام دانلود قطعه",
                retryable = true,
                cause = e,
            )
        }

        response.use { resp ->
            validateStatus(resp, ifRange)

            val contentRange = ContentRange.parse(resp.header("Content-Range"))
                ?: throw DownloadException(
                    ErrorKind.INVALID_PARTIAL,
                    "پاسخ ۲۰۶ بدون Content-Range معتبر بود.",
                )
            val rangeStart = contentRange.start
                ?: throw DownloadException(ErrorKind.INVALID_PARTIAL, "شروع بازه در پاسخ مشخص نیست.")
            val rangeEnd = contentRange.endInclusive
                ?: throw DownloadException(ErrorKind.INVALID_PARTIAL, "پایان بازه در پاسخ مشخص نیست.")

            if (rangeStart != requestStart) {
                throw DownloadException(
                    ErrorKind.INVALID_PARTIAL,
                    "بازه پاسخ ($rangeStart) با بازه درخواست ($requestStart) یکسان نیست.",
                )
            }
            if (contentRange.total != null && info.length > 0L && contentRange.total != info.length) {
                throw DownloadException(
                    ErrorKind.REMOTE_CHANGED,
                    "طول فایل روی سرور تغییر کرده است.",
                )
            }
            val expectedEnd = if (info.length > 0L) {
                requestEnd.coerceAtMost(info.length - 1L)
            } else {
                requestEnd
            }
            if (rangeEnd != expectedEnd) {
                throw DownloadException(
                    ErrorKind.INVALID_PARTIAL,
                    "بازه پاسخ ($rangeStart-$rangeEnd) با بازه درخواستی ($requestStart-$expectedEnd) هم‌خوان نیست.",
                )
            }
            val expectedBytes = rangeEnd - rangeStart + 1L
            val body = resp.body
                ?: throw DownloadException(ErrorKind.INVALID_PARTIAL, "پاسخ سرور بدنه ندارد.")
            val declaredLength = body.contentLength()
            if (declaredLength >= 0L && declaredLength != expectedBytes) {
                throw DownloadException(
                    ErrorKind.INVALID_PARTIAL,
                    "Content-Length پاسخ با Content-Range هم‌خوان نیست.",
                )
            }
            val responseEtag = resp.header("ETag")
            if (!info.etag.isNullOrBlank() && !responseEtag.isNullOrBlank() && responseEtag != info.etag) {
                throw DownloadException(ErrorKind.REMOTE_CHANGED, "ETag فایل در میانه دانلود تغییر کرد.")
            }
            val responseLastModified = resp.header("Last-Modified")
            if (info.etag.isNullOrBlank() && !info.lastModified.isNullOrBlank() &&
                !responseLastModified.isNullOrBlank() && responseLastModified != info.lastModified
            ) {
                throw DownloadException(
                    ErrorKind.REMOTE_CHANGED,
                    "Last-Modified فایل در میانه دانلود تغییر کرد.",
                )
            }

            val input = body.byteStream()
            val buffer = ByteArray(bufferSize.coerceAtLeast(4096))
            var offset = rangeStart
            var remaining = expectedBytes
            var written = 0L
            while (remaining > 0L) {
                if (isCancelled()) throw OperationCancelledException()
                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                val read = try {
                    input.read(buffer, 0, toRead)
                } catch (e: IOException) {
                    throw DownloadException(
                        ErrorKind.NETWORK,
                        e.message ?: "قطعی ارتباط در میانه دریافت قطعه",
                        retryable = true,
                        cause = e,
                    )
                }
                if (read < 0) {
                    throw DownloadException(
                        ErrorKind.INVALID_PARTIAL,
                        "بدنه پاسخ پیش از تکمیل بازه پایان یافت.",
                    )
                }
                if (read == 0) continue

                var byteBuffer = ByteBuffer.wrap(buffer, 0, read)
                var writePosition = offset
                while (byteBuffer.hasRemaining()) {
                    val count = try {
                        channel.write(byteBuffer, writePosition)
                    } catch (e: IOException) {
                        throw DownloadException(
                            ErrorKind.IO,
                            e.message ?: "نوشتن روی فایل ناموفق بود.",
                            cause = e,
                        )
                    }
                    if (count <= 0) {
                        throw DownloadException(ErrorKind.IO, "نوشتن روی فایل ناموفق بود.")
                    }
                    writePosition += count
                }
                offset = writePosition
                remaining -= read
                written += read
                onProgress(segment.index, segment.downloadedBytes + written, read)
            }
            return segment.copy(downloadedBytes = segment.downloadedBytes + written)
        }
    }

    private fun validateStatus(resp: Response, ifRange: String?) {
        when {
            resp.code == 206 -> Unit

            resp.code == 200 -> throw DownloadException(
                if (ifRange != null) ErrorKind.REMOTE_CHANGED else ErrorKind.RANGE_UNSUPPORTED,
                if (ifRange != null) {
                    "فایل روی سرور تغییر کرده است (If-Range رد شد)."
                } else {
                    "سرور درخواست بازه را نادیده گرفت و کل فایل را برگرداند."
                },
                httpCode = 200,
            )

            resp.code == 416 -> throw DownloadException(
                ErrorKind.REMOTE_CHANGED,
                "بازه درخواستی دیگر معتبر نیست (HTTP 416).",
                httpCode = 416,
            )

            resp.code == 408 || resp.code == 429 || resp.code >= 500 -> throw DownloadException(
                ErrorKind.HTTP,
                "خطای موقت سرور: HTTP ${resp.code}",
                httpCode = resp.code,
                retryable = true,
            )

            else -> throw DownloadException(
                ErrorKind.HTTP,
                "پاسخ نامعتبر سرور: HTTP ${resp.code}",
                httpCode = resp.code,
            )
        }
    }
}
