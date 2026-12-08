package com.dualnet.downloader.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.dualnet.downloader.DualNetApp
import com.dualnet.downloader.AppContainer
import com.dualnet.downloader.data.db.DownloadEntity
import com.dualnet.downloader.engine.DownloadEngine
import com.dualnet.downloader.engine.DownloadException
import com.dualnet.downloader.engine.DownloadListener
import com.dualnet.downloader.engine.EngineProgress
import com.dualnet.downloader.engine.EngineRequest
import com.dualnet.downloader.engine.EngineResult
import com.dualnet.downloader.engine.ErrorKind
import com.dualnet.downloader.engine.RemoteFileInfo
import com.dualnet.downloader.engine.Segment
import com.dualnet.downloader.model.AllocationMode
import com.dualnet.downloader.model.ConnectionMode
import com.dualnet.downloader.model.DownloadStatus
import com.dualnet.downloader.model.TransportType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs one download as a long-running foreground WorkManager job.
 *
 * - Android 8–13: WorkManager promotes the worker to a foreground data-sync service.
 * - Android 14+: the same path is used with the `dataSync` foreground service type; long transfers
 *   are also protected by the persisted state in Room, so a system stop resumes instead of
 *   restarting from zero.
 */
class DownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private val container: AppContainer
        get() = (applicationContext as DualNetApp).container

    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun getForegroundInfo(): ForegroundInfo =
        container.notifications.foregroundInfo(
            downloadId = inputData.getLong(KEY_DOWNLOAD_ID, 0L),
            fileName = "",
            permille = 0,
            statusText = "آماده‌سازی دانلود…",
            indeterminate = true,
        )

    override suspend fun doWork(): Result {
        val downloadId = inputData.getLong(KEY_DOWNLOAD_ID, 0L)
        if (downloadId <= 0L) return Result.failure()

        val repository = container.downloadRepository
        val dao = container.downloadDao
        var entity = dao.get(downloadId) ?: return Result.success()
        if (entity.status == DownloadStatus.COMPLETED || entity.status == DownloadStatus.CANCELED) {
            return Result.success()
        }

        val settings = container.settingsRepository.settings.first()
        val mode = if (settings.cellularAllowed) ConnectionMode.WIFI_CELLULAR else ConnectionMode.WIFI_ONLY
        val transportManager = container.transportManager

        setForeground(
            container.notifications.foregroundInfo(
                downloadId = downloadId,
                fileName = entity.fileName,
                permille = 0,
                statusText = "در انتظار نوبت…",
                indeterminate = true,
            ),
        )

        if (!DownloadConcurrencyGate.acquire(settings.maxConcurrentDownloads)) {
            return Result.retry()
        }

        try {
            transportManager.prepare(mode)
            repository.markDownloading(downloadId)
            entity = dao.get(downloadId) ?: return Result.success()

            val existingSegments = repository.segments(downloadId)
            val manualShares = if (settings.allocationMode == AllocationMode.MANUAL && mode.usesCellular) {
                val wifiConnections = settings.manualWifiConnections.coerceIn(1, settings.maxConnections - 1)
                mapOf(
                    TransportType.WIFI to wifiConnections,
                    TransportType.CELLULAR to (settings.maxConnections - wifiConnections),
                )
            } else {
                null
            }

            val request = EngineRequest(
                downloadId = downloadId,
                url = entity.finalUrl ?: entity.url,
                mode = mode,
                maxConnections = settings.maxConnections,
                manualShares = manualShares,
                segments = existingSegments,
                expectedEtag = entity.etag,
                expectedLastModified = entity.lastModified,
                expectedLength = entity.totalBytes,
                maxRetries = settings.retriesPerSegment,
                maxSegments = settings.maxSegments,
            )

            val engine = DownloadEngine(
                transportManager = transportManager,
                partFileStore = container.partFileStore,
            )
            val listener = PersistingListener(
                container = container,
                downloadId = downloadId,
                baseWifiBytes = entity.wifiBytes,
                baseCellularBytes = entity.cellularBytes,
                initialName = entity.fileName,
            )

            val result = engine.run(request, listener)
            when (result) {
                is EngineResult.Completed -> {
                    listener.flushSegments(result.segments)
                    val saved = try {
                        container.mediaStoreSaver.save(
                            partFile = result.file,
                            fileName = result.info.fileName,
                            mimeType = result.info.contentType,
                        )
                    } catch (e: Exception) {
                        repository.fail(
                            downloadId,
                            "ذخیره فایل در پوشه دانلودها ناموفق بود: ${e.message}",
                        )
                        container.liveStats.remove(downloadId)
                        return Result.failure()
                    }
                    repository.complete(downloadId, result.info, saved)
                    container.partFileStore.deletePart(downloadId)
                    if (settings.notificationsEnabled) {
                        container.notifications.notifyCompleted(downloadId, result.info.fileName)
                    }
                    container.notifications.cancelProgress(downloadId)
                    container.liveStats.remove(downloadId)
                    return Result.success()
                }

                is EngineResult.NetworkLost -> {
                    listener.flushSegments(result.segments)
                    repository.markQueued(downloadId, result.message)
                    container.notifications.cancelProgress(downloadId)
                    container.liveStats.remove(downloadId)
                    return Result.retry()
                }

                is EngineResult.Failed -> {
                    listener.flushSegments(result.segments)
                    val error = result.error
                    repository.fail(downloadId, error.message)
                    if (settings.notificationsEnabled) {
                        container.notifications.notifyFailed(downloadId, entity.fileName, error.message)
                    }
                    container.notifications.cancelProgress(downloadId)
                    container.liveStats.remove(downloadId)
                    val transient = error.retryable || error.kind == ErrorKind.NETWORK
                    return if (transient && runAttemptCount < 3) {
                        repository.markQueued(downloadId, error.message)
                        Result.retry()
                    } else {
                        Result.failure()
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            // Pause/cancel state is written by the repository; system stops keep the state so the
            // next run resumes from the persisted segments.
            container.liveStats.remove(downloadId)
            throw cancelled
        } finally {
            DownloadConcurrencyGate.release()
            transportManager.releaseOptionalNetworks()
            // The persistence scope is independent on purpose: the last progress snapshot must be
            // written even when the worker was cancelled by a pause request.
        }
    }

    /** Persists engine progress off the download threads, surviving worker cancellation. */
    private inner class PersistingListener(
        private val container: AppContainer,
        private val downloadId: Long,
        private val baseWifiBytes: Long,
        private val baseCellularBytes: Long,
        initialName: String,
    ) : DownloadListener {

        @Volatile
        private var lastPersistAt = 0L

        @Volatile
        private var displayName: String = initialName

        override fun onInfo(info: RemoteFileInfo) {
            displayName = info.fileName
            persistScope.launch {
                withContext(NonCancellable) {
                    runCatching { container.downloadRepository.applyRemoteInfo(downloadId, info) }
                }
            }
        }

        override fun onProgress(progress: EngineProgress, segments: List<Segment>) {
            container.liveStats.update(downloadId, progress)
            val label = when (progress.mode) {
                com.dualnet.downloader.engine.DownloadMode.MULTI_SEGMENT ->
                    "دانلود چندبخشی (${progress.segmentCount} قطعه)"

                com.dualnet.downloader.engine.DownloadMode.SINGLE_STREAM ->
                    "دانلود تک‌اتصالی (سرور Range را پشتیبانی نمی‌کند)"
            }
            container.notifications.updateProgress(downloadId, displayName, progress, label)
            val now = System.currentTimeMillis()
            if (now - lastPersistAt >= 900L) {
                lastPersistAt = now
                persistScope.launch {
                    withContext(NonCancellable) {
                        runCatching {
                            container.downloadRepository.saveProgress(
                                downloadId,
                                progress.downloadedBytes,
                                baseWifiBytes + progress.wifiBytes,
                                baseCellularBytes + progress.cellularBytes,
                            )
                            if (segments.isNotEmpty()) {
                                container.downloadRepository.saveSegments(downloadId, segments)
                            }
                        }
                    }
                }
            }
        }

        override fun onEvent(message: String) {
            persistScope.launch {
                withContext(NonCancellable) {
                    runCatching { container.downloadRepository.markQueued(downloadId, message) }
                }
            }
        }

        fun flushSegments(segments: List<Segment>) {
            if (segments.isEmpty()) return
            persistScope.launch {
                withContext(NonCancellable) {
                    runCatching { container.downloadRepository.saveSegments(downloadId, segments) }
                }
            }
        }
    }

    companion object {
        const val KEY_DOWNLOAD_ID = "download_id"
    }
}
