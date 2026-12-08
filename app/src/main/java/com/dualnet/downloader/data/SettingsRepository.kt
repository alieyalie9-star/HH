package com.dualnet.downloader.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dualnet.downloader.model.AllocationMode
import com.dualnet.downloader.model.ConnectionMode
import com.dualnet.downloader.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "dualnet_settings")

data class AppSettings(
    val connectionMode: ConnectionMode = ConnectionMode.WIFI_ONLY,
    val cellularConsent: Boolean = false,
    val maxConnections: Int = 6,
    val maxConcurrentDownloads: Int = 2,
    val allocationMode: AllocationMode = AllocationMode.DYNAMIC,
    val manualWifiConnections: Int = 4,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val notificationsEnabled: Boolean = true,
    val maxSegments: Int = 32,
    val retriesPerSegment: Int = 3,
) {
    /** True only when the user explicitly allowed cellular data. */
    val cellularAllowed: Boolean
        get() = connectionMode == ConnectionMode.WIFI_CELLULAR && cellularConsent
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val CONNECTION_MODE = stringPreferencesKey("connection_mode")
        val CELLULAR_CONSENT = booleanPreferencesKey("cellular_consent")
        val MAX_CONNECTIONS = intPreferencesKey("max_connections")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent_downloads")
        val ALLOCATION_MODE = stringPreferencesKey("allocation_mode")
        val MANUAL_WIFI_CONNECTIONS = intPreferencesKey("manual_wifi_connections")
        val THEME = stringPreferencesKey("theme_mode")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val MAX_SEGMENTS = intPreferencesKey("max_segments")
        val RETRIES = intPreferencesKey("retries_per_segment")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            connectionMode = prefs[Keys.CONNECTION_MODE]
                ?.let { runCatching { ConnectionMode.valueOf(it) }.getOrNull() }
                ?: ConnectionMode.WIFI_ONLY,
            cellularConsent = prefs[Keys.CELLULAR_CONSENT] ?: false,
            maxConnections = (prefs[Keys.MAX_CONNECTIONS] ?: 6).coerceIn(2, 16),
            maxConcurrentDownloads = (prefs[Keys.MAX_CONCURRENT] ?: 2).coerceIn(1, 5),
            allocationMode = prefs[Keys.ALLOCATION_MODE]
                ?.let { runCatching { AllocationMode.valueOf(it) }.getOrNull() }
                ?: AllocationMode.DYNAMIC,
            manualWifiConnections = (prefs[Keys.MANUAL_WIFI_CONNECTIONS] ?: 4).coerceIn(1, 15),
            themeMode = prefs[Keys.THEME]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS] ?: true,
            maxSegments = (prefs[Keys.MAX_SEGMENTS] ?: 32).coerceIn(1, 64),
            retriesPerSegment = (prefs[Keys.RETRIES] ?: 3).coerceIn(0, 10),
        )
    }

    suspend fun setConnectionMode(mode: ConnectionMode) {
        context.dataStore.edit { it[Keys.CONNECTION_MODE] = mode.name }
    }

    suspend fun setCellularConsent(allowed: Boolean) {
        context.dataStore.edit { it[Keys.CELLULAR_CONSENT] = allowed }
    }

    suspend fun setMaxConnections(value: Int) {
        context.dataStore.edit { it[Keys.MAX_CONNECTIONS] = value.coerceIn(2, 16) }
    }

    suspend fun setMaxConcurrentDownloads(value: Int) {
        context.dataStore.edit { it[Keys.MAX_CONCURRENT] = value.coerceIn(1, 5) }
    }

    suspend fun setAllocationMode(mode: AllocationMode) {
        context.dataStore.edit { it[Keys.ALLOCATION_MODE] = mode.name }
    }

    suspend fun setManualWifiConnections(value: Int) {
        context.dataStore.edit { it[Keys.MANUAL_WIFI_CONNECTIONS] = value.coerceIn(1, 15) }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME] = mode.name }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NOTIFICATIONS] = enabled }
    }
}
