package com.dualnet.downloader.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dualnet.downloader.DualNetApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val downloadId = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L)
        if (downloadId <= 0L) return
        val application = context.applicationContext as? DualNetApp ?: return
        val repository = application.container.downloadRepository
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_PAUSE -> repository.pause(downloadId)
                    ACTION_RESUME -> repository.resume(downloadId)
                    ACTION_CANCEL -> repository.cancel(downloadId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.dualnet.downloader.action.PAUSE"
        const val ACTION_RESUME = "com.dualnet.downloader.action.RESUME"
        const val ACTION_CANCEL = "com.dualnet.downloader.action.CANCEL"
        const val EXTRA_DOWNLOAD_ID = "extra_download_id"
    }
}
