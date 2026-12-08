package com.dualnet.downloader.data

import android.content.Intent
import androidx.work.await
import com.dualnet.downloader.data.db.DownloadDao
import com.dualnet.downloader.data.db.DownloadEntity
import com.dualnet.downloader.data.db.SegmentEntity
import com.dualnet.downloader.engine.FileNames
import com.dualnet.downloader.engine.PartFileStore
import com.dualnet.downloader.engine.RemoteFileInfo
import com.dualnet.downloader.engine.Segment
import com.dualnet.downloader.model.ConnectionMode
import com.dualnet.downloader.model.DownloadStatus
import com.dualnet.downloader.service.DownloadScheduler
import com.dualnet.downloader.storage.DownloadedFiles
import com.dualnet.downloader.storage.SavedFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class DownloadRepository(
    private val dao: DownloadDao,
    private val scheduler: DownloadScheduler,
    private val settingsRepository: SettingsRepository,
    private val partFileStore: PartFileStore,
    private val downloadedFiles: DownloadedFiles,
    private val liveStats: LiveStatsStore,
) {

    fun observeAll(): Flow<List<DownloadEntity>> = dao.observeAll()

    fun observeActive(): Flow<List<DownloadEntity>> = dao.observeActive()

    fun observeCompleted(): Flow<List<DownloadEntity>> = dao.observeCompleted()

    fun observe(id: Long): Flow<DownloadEntity?> = dao.observe(id)

    suspend fun get(id: Long): DownloadEntity? = dao.get(id)

    suspend fun segments(downloadId: Long): List<Segment> =
        dao.segments(downloadId).map {
            Segment(
                index = it.segmentIndex,
                start = it.startByte,
                endExclusive = it.endByte,
                downloadedBytes = it.downloadedBytes,
            )
        }

    suspend fun addDownload(rawUrl: String): Long {
        val normalized = normalizeUrl(rawUrl)
        val id = dao.insert(
            DownloadEntity(
                url = normalized,
                fileName = FileNames.fromUrl(normalized),
            ),
        )
        enqueue(id)
        return id
    }

    suspend fun enqueue(id: Long) {
        val entity = dao.get(id) ?: return
        if (entity.status == DownloadStatus.COMPLETED) return
        val settings = settingsRepository.settings.first()
        val mode = if (settings.cellularAllowed) ConnectionMode.WIFI_CELLULAR else ConnectionMode.WIFI_ONLY
        dao.updateStatus(id, DownloadStatus.QUEUED, null, System.currentTimeMillis())
        scheduler.enqueue(id, mode)
    }

    suspend fun pause(id: Long) {
        scheduler.cancel(id).await()
        dao.updateStatus(id, DownloadStatus.PAUSED, null, System.currentTimeMillis())
        liveStats.remove(id)
    }

    suspend fun resume(id: Long) {
        enqueue(id)
    }

    suspend fun retry(id: Long) {
        val entity = dao.get(id) ?: return
        if (entity.status == DownloadStatus.COMPLETED) return
        enqueue(id)
    }

    suspend fun cancel(id: Long) {
        scheduler.cancel(id).await()
        dao.clearSegments(id)
        dao.updateStatus(id, DownloadStatus.CANCELED, null, System.currentTimeMillis())
        partFileStore.deletePart(id)
        liveStats.remove(id)
    }

    suspend fun delete(id: Long) {
        val entity = dao.get(id)
        scheduler.cancel(id)
        if (entity != null) downloadedFiles.delete(entity.localUri)
        partFileStore.deletePart(id)
        dao.delete(id)
        liveStats.remove(id)
    }

    suspend fun openIntent(id: Long): Intent? {
        val entity = dao.get(id) ?: return null
        val uri = entity.localUri ?: return null
        return downloadedFiles.openIntent(uri, entity.mimeType)
    }

    /** Re-enqueues downloads that were interrupted by a process death or reboot. */
    suspend fun reconcileInterruptedDownloads() {
        for (entity in dao.interrupted()) {
            dao.updateStatus(entity.id, DownloadStatus.QUEUED, null, System.currentTimeMillis())
            enqueue(entity.id)
        }
        for (entity in dao.queued()) {
            enqueue(entity.id)
        }
    }

    // ---- Worker callbacks -------------------------------------------------

    suspend fun markDownloading(id: Long) {
        dao.updateStatus(id, DownloadStatus.DOWNLOADING, null, System.currentTimeMillis())
    }

    suspend fun applyRemoteInfo(id: Long, info: RemoteFileInfo) {
        dao.updateRemoteInfo(
            id = id,
            finalUrl = info.finalUrl,
            fileName = info.fileName,
            mimeType = info.contentType,
            totalBytes = info.length,
            etag = info.etag,
            lastModified = info.lastModified,
            rangeSupported = info.rangeSupported,
            status = DownloadStatus.DOWNLOADING,
            now = System.currentTimeMillis(),
        )
    }

    suspend fun saveProgress(id: Long, downloadedBytes: Long, wifiBytes: Long, cellularBytes: Long) {
        dao.updateProgress(id, downloadedBytes, wifiBytes, cellularBytes, System.currentTimeMillis())
    }

    suspend fun saveSegments(id: Long, segments: List<Segment>) {
        dao.clearSegments(id)
        if (segments.isNotEmpty()) {
            dao.upsertSegments(
                segments.map {
                    SegmentEntity(
                        downloadId = id,
                        segmentIndex = it.index,
                        startByte = it.start,
                        endByte = it.endExclusive,
                        downloadedBytes = it.downloadedBytes,
                    )
                },
            )
        }
    }

    suspend fun markQueued(id: Long, message: String?) {
        dao.updateStatus(id, DownloadStatus.QUEUED, message, System.currentTimeMillis())
    }

    suspend fun complete(id: Long, info: RemoteFileInfo, saved: SavedFile) {
        dao.markCompleted(
            id = id,
            downloadedBytes = info.length,
            totalBytes = info.length,
            mimeType = info.contentType,
            localUri = saved.uri.toString(),
            fileName = saved.displayName,
            now = System.currentTimeMillis(),
        )
    }

    suspend fun fail(id: Long, message: String) {
        dao.updateStatus(id, DownloadStatus.FAILED, message, System.currentTimeMillis())
    }

    private fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("آدرس دانلود را وارد کنید.")
        val parsed = trimmed.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("آدرس وارد‌شده معتبر نیست.")
        if (!parsed.isHttps && parsed.scheme != "http") {
            throw IllegalArgumentException("فقط آدرس‌های http و https پشتیبانی می‌شوند.")
        }
        return parsed.toString()
    }
}
