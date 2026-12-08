package com.dualnet.downloader.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dualnet.downloader.AppContainer
import com.dualnet.downloader.data.AppSettings
import com.dualnet.downloader.model.AllocationMode
import com.dualnet.downloader.model.ConnectionMode
import com.dualnet.downloader.model.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val settings: StateFlow<AppSettings> = container.settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    fun setConnectionMode(mode: ConnectionMode) {
        viewModelScope.launch {
            container.settingsRepository.setConnectionMode(mode)
            if (mode == ConnectionMode.WIFI_ONLY) {
                container.transportManager.releaseOptionalNetworks()
            }
        }
    }

    fun enableCellular() {
        viewModelScope.launch {
            container.settingsRepository.setCellularConsent(true)
            container.settingsRepository.setConnectionMode(ConnectionMode.WIFI_CELLULAR)
        }
    }

    fun disableCellular() {
        viewModelScope.launch {
            container.settingsRepository.setCellularConsent(false)
            container.settingsRepository.setConnectionMode(ConnectionMode.WIFI_ONLY)
            container.transportManager.releaseOptionalNetworks()
        }
    }

    fun setMaxConnections(value: Int) {
        viewModelScope.launch { container.settingsRepository.setMaxConnections(value) }
    }

    fun setMaxConcurrentDownloads(value: Int) {
        viewModelScope.launch { container.settingsRepository.setMaxConcurrentDownloads(value) }
    }

    fun setAllocationMode(mode: AllocationMode) {
        viewModelScope.launch { container.settingsRepository.setAllocationMode(mode) }
    }

    fun setManualWifiConnections(value: Int) {
        viewModelScope.launch { container.settingsRepository.setManualWifiConnections(value) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { container.settingsRepository.setThemeMode(mode) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.setNotificationsEnabled(enabled) }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { SettingsViewModel(container) }
        }
    }
}
