package com.dualnet.downloader.engine

import com.dualnet.downloader.model.ConnectionMode
import com.dualnet.downloader.model.TransportType
import java.io.File

internal const val USER_AGENT = "DualNetDownloader/1.0 (Android)"

/** Metadata of the remote file, discovered with a ranged probe request. */
data class RemoteFileInfo(
    val url: String,
    val finalUrl: String,
    /** Total size in bytes, or -1 when the server does not report it. */
    val length: Long,
    val rangeSupported: Boolean,
    val etag: String? = null,
    val lastModified: String? = null,
    val contentType: String? = null,
    val fileName: String,
    val acceptRanges: String? = null,
)

/**
 * One contiguous byte range of the target file. [start] is inclusive, [endExclusive] exclusive,
 * therefore every byte of the file is covered by exactly one segment.
 */
data class Segment(
    val index: Int,
    val start: Long,
    val endExclusive: Long,
    val downloadedBytes: Long = 0L,
) {
    val length: Long get() = endExclusive - start
    val remaining: Long get() = (length - downloadedBytes).coerceAtLeast(0L)
    val isComplete: Boolean get() = downloadedBytes >= length
    val nextStart: Long get() = start + downloadedBytes
}

data class EngineRequest(
    val downloadId: Long,
    val url: String,
    val mode: ConnectionMode = ConnectionMode.WIFI_CELLULAR,
    val maxConnections: Int = 6,
    /** Explicit connection counts per transport for manual allocation mode. */
    val manualShares: Map<TransportType, Int>? = null,
    /** Persisted segment state from a previous attempt (resume). */
    val segments: List<Segment> = emptyList(),
    val expectedEtag: String? = null,
    val expectedLastModified: String? = null,
    val expectedLength: Long = -1L,
    val maxRetries: Int = 3,
    val bufferSize: Int = 64 * 1024,
    val minSegmentBytes: Long = 1L shl 20,
    val maxSegments: Int = 32,
    val restartOnRemoteChange: Boolean = true,
)

enum class DownloadMode { MULTI_SEGMENT, SINGLE_STREAM }

data class EngineProgress(
    val totalBytes: Long,
    val downloadedBytes: Long,
    val wifiBytes: Long,
    val cellularBytes: Long,
    val wifiSpeedBps: Double,
    val cellularSpeedBps: Double,
    val totalSpeedBps: Double,
    val activeTransports: Set<TransportType>,
    val mode: DownloadMode,
    val segmentCount: Int,
    val etaSeconds: Long?,
)

interface DownloadListener {
    fun onInfo(info: RemoteFileInfo)

    fun onProgress(progress: EngineProgress, segments: List<Segment>)

    fun onEvent(message: String)
}

enum class ErrorKind {
    HTTP,
    RANGE_UNSUPPORTED,
    REMOTE_CHANGED,
    INVALID_PARTIAL,
    NETWORK,
    IO,
    NO_SPACE,
    INVALID_URL,
    UNKNOWN,
}

class DownloadException(
    val kind: ErrorKind,
    override val message: String,
    val httpCode: Int? = null,
    val retryable: Boolean = false,
    cause: Throwable? = null,
) : Exception(message, cause)

sealed interface EngineResult {
    data class Completed(
        val info: RemoteFileInfo,
        val file: File,
        val segments: List<Segment>,
        val usedCellular: Boolean,
        /** True when the file had to be fetched again because the remote copy changed. */
        val restarted: Boolean = false,
    ) : EngineResult

    data class NetworkLost(
        val info: RemoteFileInfo?,
        val segments: List<Segment>,
        val message: String,
    ) : EngineResult

    data class Failed(
        val error: DownloadException,
        val info: RemoteFileInfo?,
        val segments: List<Segment>,
    ) : EngineResult
}
