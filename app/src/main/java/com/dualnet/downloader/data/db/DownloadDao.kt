package com.dualnet.downloader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.dualnet.downloader.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'DOWNLOADING') ORDER BY createdAt ASC")
    fun observeActive(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' ORDER BY completedAt DESC")
    fun observeCompleted(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    fun observe(id: Long): Flow<DownloadEntity?>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun get(id: Long): DownloadEntity?

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'DOWNLOADING'")
    suspend fun downloadingCount(): Int

    @Query("SELECT * FROM downloads WHERE status = 'DOWNLOADING'")
    suspend fun interrupted(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE status = 'QUEUED'")
    suspend fun queued(): List<DownloadEntity>

    @Insert
    suspend fun insert(entity: DownloadEntity): Long

    @Update
    suspend fun update(entity: DownloadEntity)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: Long)

    @Query(
        "UPDATE downloads SET finalUrl = :finalUrl, fileName = :fileName, mimeType = :mimeType, " +
            "totalBytes = :totalBytes, etag = :etag, lastModified = :lastModified, " +
            "rangeSupported = :rangeSupported, status = :status, updatedAt = :now, errorMessage = NULL " +
            "WHERE id = :id",
    )
    suspend fun updateRemoteInfo(
        id: Long,
        finalUrl: String,
        fileName: String,
        mimeType: String?,
        totalBytes: Long,
        etag: String?,
        lastModified: String?,
        rangeSupported: Boolean,
        status: DownloadStatus,
        now: Long,
    )

    @Query(
        "UPDATE downloads SET downloadedBytes = :downloadedBytes, wifiBytes = :wifiBytes, " +
            "cellularBytes = :cellularBytes, updatedAt = :now WHERE id = :id",
    )
    suspend fun updateProgress(
        id: Long,
        downloadedBytes: Long,
        wifiBytes: Long,
        cellularBytes: Long,
        now: Long,
    )

    @Query("UPDATE downloads SET status = :status, errorMessage = :error, updatedAt = :now WHERE id = :id")
    suspend fun updateStatus(id: Long, status: DownloadStatus, error: String?, now: Long)

    @Query(
        "UPDATE downloads SET status = 'COMPLETED', downloadedBytes = :downloadedBytes, " +
            "totalBytes = :totalBytes, mimeType = :mimeType, localUri = :localUri, fileName = :fileName, " +
            "errorMessage = NULL, completedAt = :now, updatedAt = :now WHERE id = :id",
    )
    suspend fun markCompleted(
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        mimeType: String?,
        localUri: String,
        fileName: String,
        now: Long,
    )

    @Query("SELECT * FROM segments WHERE downloadId = :downloadId ORDER BY segmentIndex ASC")
    suspend fun segments(downloadId: Long): List<SegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSegments(segments: List<SegmentEntity>)

    @Query("DELETE FROM segments WHERE downloadId = :downloadId")
    suspend fun clearSegments(downloadId: Long)

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'COMPLETED'")
    suspend fun completedCount(): Int
}
