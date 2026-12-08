package com.dualnet.downloader.ui.viewmodel

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dualnet.downloader.AppContainer
import com.dualnet.downloader.data.db.DownloadEntity
import com.dualnet.downloader.engine.EngineProgress
import com.dualnet.downloader.model.DownloadStatus
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class DownloadFilter(val label: String) {
    ALL("همه"),
    ACTIVE("در حال دانلود"),
    PAUSED("متوقف"),
    COMPLETED("کامل شده"),
    FAILED("ناموفق"),
    ;

    fun matches(status: DownloadStatus): Boolean = when (this) {
        ALL -> true
        ACTIVE -> status == DownloadStatus.DOWNLOADING || status == DownloadStatus.QUEUED
        PAUSED -> status == DownloadStatus.PAUSED
        COMPLETED -> status == DownloadStatus.COMPLETED
        FAILED -> status == DownloadStatus.FAILED || status == DownloadStatus.CANCELED
    }
}

class DownloadsViewModel(
    private val container: AppContainer,
    private val appContext: Context,
) : ViewModel() {

    val downloads: StateFlow<List<DownloadEntity>> =
        container.downloadRepository.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val liveProgress: StateFlow<Map<Long, EngineProgress>> = container.liveStats.stats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _filter = MutableStateFlow(DownloadFilter.ALL)
    val filter: StateFlow<DownloadFilter> = _filter.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 5)
    val messages = _messages.asSharedFlow()

    fun setFilter(filter: DownloadFilter) {
        _filter.value = filter
    }

    fun addDownload(url: String) {
        viewModelScope.launch {
            try {
                container.downloadRepository.addDownload(url)
                _messages.emit("دانلود به صف اضافه شد.")
            } catch (e: IllegalArgumentException) {
                _messages.emit(e.message ?: "آدرس وارد‌شده معتبر نیست.")
            } catch (e: Exception) {
                _messages.emit("افزودن دانلود ناموفق بود: ${e.message}")
            }
        }
    }

    fun pause(id: Long) {
        viewModelScope.launch {
            runCatching { container.downloadRepository.pause(id) }
                .onFailure { _messages.emit("توقف دانلود ناموفق بود.") }
        }
    }

    fun resume(id: Long) {
        viewModelScope.launch {
            runCatching { container.downloadRepository.resume(id) }
                .onFailure { _messages.emit("ادامه دانلود ناموفق بود.") }
        }
    }

    fun cancel(id: Long) {
        viewModelScope.launch {
            runCatching { container.downloadRepository.cancel(id) }
                .onFailure { _messages.emit("لغو دانلود ناموفق بود.") }
        }
    }

    fun retry(id: Long) {
        viewModelScope.launch {
            runCatching { container.downloadRepository.retry(id) }
                .onFailure { _messages.emit("تلاش دوباره ناموفق بود.") }
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            runCatching { container.downloadRepository.delete(id) }
                .onFailure { _messages.emit("حذف دانلود ناموفق بود.") }
        }
    }

    fun open(id: Long) {
        viewModelScope.launch {
            val intent = container.downloadRepository.openIntent(id)
            if (intent == null) {
                _messages.emit("فایل دانلود‌شده یافت نشد.")
                return@launch
            }
            try {
                appContext.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                _messages.emit("برنامه‌ای برای باز کردن این نوع فایل نصب نیست.")
            } catch (e: SecurityException) {
                _messages.emit("دسترسی به فایل دانلود‌شده ممکن نبود.")
            }
        }
    }

    companion object {
        fun factory(container: AppContainer, context: Context): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { DownloadsViewModel(container, context.applicationContext) }
            }
    }
}
