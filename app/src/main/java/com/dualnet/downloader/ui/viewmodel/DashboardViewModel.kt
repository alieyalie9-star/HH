package com.dualnet.downloader.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dualnet.downloader.AppContainer
import com.dualnet.downloader.data.AggregateLiveStats
import com.dualnet.downloader.data.AppSettings
import com.dualnet.downloader.data.db.DownloadEntity
import com.dualnet.downloader.engine.EngineProgress
import com.dualnet.downloader.model.ConnectionMode
import com.dualnet.downloader.net.NetworkStatus
import com.dualnet.downloader.net.android.NetworkDiagnostics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class DashboardViewModel(private val container: AppContainer) : ViewModel() {

    val settings: StateFlow<AppSettings> = container.settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val activeDownloads: StateFlow<List<DownloadEntity>> =
        container.downloadRepository.observeActive()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allDownloads: StateFlow<List<DownloadEntity>> =
        container.downloadRepository.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val liveStats: StateFlow<AggregateLiveStats> = container.liveStats.aggregate
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AggregateLiveStats())

    val liveProgress: StateFlow<Map<Long, EngineProgress>> = container.liveStats.stats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _networkStatus = MutableStateFlow(container.transportManager.status())
    val networkStatus: StateFlow<NetworkStatus> = _networkStatus.asStateFlow()

    private val _diagnostics = MutableStateFlow<NetworkDiagnostics?>(null)
    val diagnostics: StateFlow<NetworkDiagnostics?> = _diagnostics.asStateFlow()

    private val _checkingNetwork = MutableStateFlow(false)
    val checkingNetwork: StateFlow<Boolean> = _checkingNetwork.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 5)
    val messages = _messages.asSharedFlow()

    init {
        viewModelScope.launch {
            while (isActive) {
                _networkStatus.value = container.transportManager.status()
                delay(2_500L)
            }
        }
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
        }
    }

    fun resume(id: Long) {
        viewModelScope.launch {
            runCatching { container.downloadRepository.resume(id) }
        }
    }

    fun cancel(id: Long) {
        viewModelScope.launch {
            runCatching { container.downloadRepository.cancel(id) }
        }
    }

    fun retry(id: Long) {
        viewModelScope.launch {
            runCatching { container.downloadRepository.retry(id) }
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            runCatching { container.downloadRepository.delete(id) }
        }
    }

    fun checkSimultaneousNetworks() {
        if (_checkingNetwork.value) return
        viewModelScope.launch {
            val target = allDownloads.value.firstOrNull { !it.finalUrl.isNullOrBlank() }?.finalUrl
                ?: allDownloads.value.firstOrNull()?.url
            if (target == null) {
                _messages.emit("برای بررسی همزمانی شبکه، ابتدا یک دانلود اضافه کنید.")
                return@launch
            }
            _checkingNetwork.value = true
            try {
                container.transportManager.prepare(ConnectionMode.WIFI_CELLULAR)
                _diagnostics.value = container.transportManager.diagnose(target)
                _networkStatus.value = container.transportManager.status()
            } catch (e: Exception) {
                _messages.emit("بررسی همزمانی شبکه ناموفق بود: ${e.message}")
            } finally {
                _checkingNetwork.value = false
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        container.transportManager.releaseOptionalNetworks()
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { DashboardViewModel(container) }
        }
    }
}
