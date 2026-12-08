package com.dualnet.downloader.engine

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Downloads the whole file over a single connection. Used when the server does not support byte
 * ranges, or the length is unknown. The part file is truncated first, so a complete `200` response
 * can never be appended into an existing partial file.
 */
class SingleStreamDownloader(private val defaultBufferSize: Int = 64 * 1024) {

    fun download(
        client: OkHttpClient,
        info: RemoteFileInfo,
        channel: FileChannel,
        isCancelled: () -> Boolean,
        onProgress: (downloadedBytes: Long, deltaBytes: Int) -> Unit,
        bufferSize: Int = defaultBufferSize,
        activeCalls: ActiveCalls? = null,
    ): Long {
        channel.truncate(0L)
        val request = Request.Builder()
            .url(info.finalUrl)
            .header("Accept-Encoding", "identity")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        val response = try {
            if (activeCalls != null) {
                activeCalls.execute(client, request)
            } else {
                client.newCall(request).execute()
            }
        } catch (e: IOException) {
            throw DownloadException(
                ErrorKind.NETWORK,
                e.message ?: "قطعی ارتباط هنگام دانلود",
                retryable = true,
                cause = e,
            )
        }

        response.use { resp ->
            if (resp.code == 200) {
                // Ok, plain full body.
            } else if (resp.code == 206) {
                val contentRange = ContentRange.parse(resp.header("Content-Range"))
                if (contentRange?.start != 0L) {
                    throw DownloadException(
                        ErrorKind.INVALID_PARTIAL,
                        "پاسخ جزئی از ابتدای فایل شروع نمی‌شود.",
                    )
                }
            } else if (resp.code == 408 || resp.code == 429 || resp.code >= 500) {
                throw DownloadException(
                    ErrorKind.HTTP,
                    "خطای موقت سرور: HTTP ${resp.code}",
                    httpCode = resp.code,
                    retryable = true,
                )
            } else {
                throw DownloadException(
                    ErrorKind.HTTP,
                    "پاسخ نامعتبر سرور: HTTP ${resp.code}",
                    httpCode = resp.code,
                )
            }

            val body = resp.body
                ?: throw DownloadException(ErrorKind.INVALID_PARTIAL, "پاسخ سرور بدنه ندارد.")
            val declaredLength = body.contentLength()
            if (info.length > 0L && declaredLength > 0L && declaredLength != info.length) {
                throw DownloadException(
                    ErrorKind.REMOTE_CHANGED,
                    "طول فایل روی سرور تغییر کرده است.",
                )
            }
            val input = body.byteStream()
            val buffer = ByteArray(bufferSize.coerceAtLeast(4096))
            var offset = 0L
            var written = 0L
            while (true) {
                if (isCancelled()) throw OperationCancelledException()
                val read = try {
                    input.read(buffer, 0, buffer.size)
                } catch (e: IOException) {
                    throw DownloadException(
                        ErrorKind.NETWORK,
                        e.message ?: "قطعی ارتباط در میانه دریافت",
                        retryable = true,
                        cause = e,
                    )
                }
                if (read < 0) break
                if (read == 0) continue
                if (info.length > 0L && written + read > info.length) {
                    throw DownloadException(
                        ErrorKind.INVALID_PARTIAL,
                        "سرور بیش از اندازه اعلام‌شده داده فرستاد.",
                    )
                }
                var byteBuffer = ByteBuffer.wrap(buffer, 0, read)
                var writePosition = offset
                while (byteBuffer.hasRemaining()) {
                    val count = channel.write(byteBuffer, writePosition)
                    if (count <= 0) {
                        throw DownloadException(ErrorKind.IO, "نوشتن روی فایل ناموفق بود.")
                    }
                    writePosition += count
                }
                offset = writePosition
                written += read
                onProgress(written, read)
            }

            if (info.length > 0L && written != info.length) {
                throw DownloadException(
                    ErrorKind.INVALID_PARTIAL,
                    "حجم دریافتی ($written) با حجم اعلام‌شده فایل (${info.length}) برابر نیست.",
                )
            }
            return written
        }
    }
}
