package com.dualnet.downloader.service

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.dualnet.downloader.model.ConnectionMode
import java.util.concurrent.TimeUnit

/**
 * Schedules downloads with WorkManager. Wi-Fi-only mode requires an unmetered network, while
 * dual-network mode accepts any connected network and requests cellular explicitly inside the
 * worker.
 */
class DownloadScheduler(private val context: Context) {

    fun enqueue(downloadId: Long, mode: ConnectionMode): Operation {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (mode == ConnectionMode.WIFI_ONLY) NetworkType.UNMETERED else NetworkType.CONNECTED,
            )
            .build()

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_DOWNLOAD_ID to downloadId))
            .setConstraints(constraints)
            .addTag(TAG_ALL)
            .addTag(tagFor(downloadId))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
            .build()

        return WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueName(downloadId),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancel(downloadId: Long): Operation =
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(downloadId))

    companion object {
        const val TAG_ALL = "dualnet_downloads"

        fun tagFor(downloadId: Long): String = "download_$downloadId"

        fun uniqueName(downloadId: Long): String = "dualnet_download_$downloadId"
    }
}
