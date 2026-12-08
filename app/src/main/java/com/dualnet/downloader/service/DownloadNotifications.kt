package com.dualnet.downloader.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ForegroundInfo
import com.dualnet.downloader.R
import com.dualnet.downloader.engine.EngineProgress
import com.dualnet.downloader.ui.MainActivity
import java.util.concurrent.ConcurrentHashMap

class DownloadNotifications(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)
    private val lastProgressUpdate = ConcurrentHashMap<Long, Long>()

    fun createChannels() {
        val progress = NotificationChannel(
            CHANNEL_PROGRESS,
            "پیشرفت دانلود",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "نوار پیشرفت دانلودهای در حال اجرا"
            setShowBadge(false)
        }
        val events = NotificationChannel(
            CHANNEL_EVENTS,
            "پایان دانلود",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "اطلاع‌رسانی دانلود کامل‌شده یا ناموفق"
        }
        manager.createNotificationChannel(progress)
        manager.createNotificationChannel(events)
    }

    fun foregroundInfo(
        downloadId: Long,
        fileName: String,
        permille: Int,
        statusText: String,
        indeterminate: Boolean = false,
    ): ForegroundInfo = ForegroundInfo(
        progressNotificationId(downloadId),
        buildProgressNotification(downloadId, fileName, permille, statusText, indeterminate),
    )

    fun updateProgress(
        downloadId: Long,
        fileName: String,
        progress: EngineProgress,
        modeLabel: String,
    ) {
        val now = System.currentTimeMillis()
        val last = lastProgressUpdate[downloadId] ?: 0L
        if (now - last < 900L) return
        lastProgressUpdate[downloadId] = now
        val permille = if (progress.totalBytes > 0L) {
            ((progress.downloadedBytes * 1000L) / progress.totalBytes).toInt().coerceIn(0, 1000)
        } else {
            0
        }
        val notification = buildProgressNotification(
            downloadId = downloadId,
            fileName = fileName,
            permille = permille,
            statusText = "$modeLabel • ${formatBytes(progress.totalSpeedBps)}/ث",
            indeterminate = progress.totalBytes <= 0L,
        )
        runCatching { manager.notify(progressNotificationId(downloadId), notification) }
    }

    fun notifyCompleted(downloadId: Long, fileName: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("دانلود کامل شد")
            .setContentText(fileName)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
        runCatching { manager.notify(eventNotificationId(downloadId), notification) }
        manager.cancel(progressNotificationId(downloadId))
        lastProgressUpdate.remove(downloadId)
    }

    fun notifyFailed(downloadId: Long, fileName: String, message: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("دانلود ناموفق بود")
            .setContentText("$fileName — $message")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$fileName\n$message"))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
        runCatching { manager.notify(eventNotificationId(downloadId), notification) }
        manager.cancel(progressNotificationId(downloadId))
        lastProgressUpdate.remove(downloadId)
    }

    fun cancelProgress(downloadId: Long) {
        manager.cancel(progressNotificationId(downloadId))
        lastProgressUpdate.remove(downloadId)
    }

    private fun buildProgressNotification(
        downloadId: Long,
        fileName: String,
        permille: Int,
        statusText: String,
        indeterminate: Boolean,
    ): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(fileName.ifBlank { "دانلود" })
            .setContentText(statusText)
            .setProgress(1000, permille, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "توقف", actionIntent(downloadId, NotificationActionReceiver.ACTION_PAUSE, 1))
            .addAction(0, "لغو", actionIntent(downloadId, NotificationActionReceiver.ACTION_CANCEL, 2))
        return builder.build()
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(downloadId: Long, action: String, offset: Int): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(NotificationActionReceiver.EXTRA_DOWNLOAD_ID, downloadId)
        }
        return PendingIntent.getBroadcast(
            context,
            downloadId.toInt() * 10 + offset,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun formatBytes(bytesPerSecond: Double): String {
        val value = bytesPerSecond.coerceAtLeast(0.0)
        val units = arrayOf("B", "KB", "MB", "GB")
        var size = value
        var index = 0
        while (size >= 1024.0 && index < units.lastIndex) {
            size /= 1024.0
            index++
        }
        return String.format("%.1f %s", size, units[index])
    }

    private fun progressNotificationId(downloadId: Long): Int = (PROGRESS_BASE + downloadId % 100_000).toInt()

    private fun eventNotificationId(downloadId: Long): Int = (EVENT_BASE + downloadId % 100_000).toInt()

    companion object {
        private const val CHANNEL_PROGRESS = "dualnet_progress"
        private const val CHANNEL_EVENTS = "dualnet_events"
        private const val PROGRESS_BASE = 1_000
        private const val EVENT_BASE = 500_000
    }
}
