package com.dualnet.downloader

import android.content.Context
import com.dualnet.downloader.data.DownloadRepository
import com.dualnet.downloader.data.LiveStatsStore
import com.dualnet.downloader.data.SettingsRepository
import com.dualnet.downloader.data.db.AppDatabase
import com.dualnet.downloader.data.db.DownloadDao
import com.dualnet.downloader.engine.FilePartFileStore
import com.dualnet.downloader.net.android.AndroidTransportManager
import com.dualnet.downloader.service.DownloadNotifications
import com.dualnet.downloader.service.DownloadScheduler
import com.dualnet.downloader.storage.DownloadedFiles
import com.dualnet.downloader.storage.MediaStoreSaver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class AppContainer(private val context: Context) {

    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: AppDatabase by lazy { AppDatabase.build(context) }
    val downloadDao: DownloadDao by lazy { database.downloadDao() }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(context) }
    val partFileStore: FilePartFileStore by lazy {
        FilePartFileStore(File(context.filesDir, "parts"))
    }
    val liveStats: LiveStatsStore by lazy { LiveStatsStore() }
    val transportManager: AndroidTransportManager by lazy { AndroidTransportManager(context) }
    val mediaStoreSaver: MediaStoreSaver by lazy { MediaStoreSaver(context) }
    val downloadedFiles: DownloadedFiles by lazy { DownloadedFiles(context) }
    val notifications: DownloadNotifications by lazy { DownloadNotifications(context) }
    val scheduler: DownloadScheduler by lazy { DownloadScheduler(context) }
    val downloadRepository: DownloadRepository by lazy {
        DownloadRepository(
            dao = downloadDao,
            scheduler = scheduler,
            settingsRepository = settingsRepository,
            partFileStore = partFileStore,
            downloadedFiles = downloadedFiles,
            liveStats = liveStats,
        )
    }

    fun initialize() {
        notifications.createChannels()
        applicationScope.launch(Dispatchers.IO) {
            runCatching { downloadRepository.reconcileInterruptedDownloads() }
        }
    }
}
