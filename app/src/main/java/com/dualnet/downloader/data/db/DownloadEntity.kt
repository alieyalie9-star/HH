package com.dualnet.downloader.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.dualnet.downloader.model.DownloadStatus

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val url: String,
    val finalUrl: String? = null,
    val fileName: String,
    val mimeType: String? = null,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val wifiBytes: Long = 0L,
    val cellularBytes: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val rangeSupported: Boolean = false,
    val etag: String? = null,
    val lastModified: String? = null,
    val localUri: String? = null,
    val partPath: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

    val remainingBytes: Long
        get() = if (totalBytes > 0L) (totalBytes - downloadedBytes).coerceAtLeast(0L) else -1L
}

@Entity(
    tableName = "segments",
    primaryKeys = ["downloadId", "segmentIndex"],
)
data class SegmentEntity(
    val downloadId: Long,
    val segmentIndex: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long,
)
