package com.dualnet.downloader.data

import com.dualnet.downloader.engine.EngineProgress
import com.dualnet.downloader.model.TransportType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

data class AggregateLiveStats(
    val totalSpeedBps: Double = 0.0,
    val wifiSpeedBps: Double = 0.0,
    val cellularSpeedBps: Double = 0.0,
    val activeTransports: Set<TransportType> = emptySet(),
    val downloadingCount: Int = 0,
)

/** Live per-download progress for the UI, kept in memory between database writes. */
class LiveStatsStore {
    private val _stats = MutableStateFlow<Map<Long, EngineProgress>>(emptyMap())
    val stats: StateFlow<Map<Long, EngineProgress>> = _stats.asStateFlow()

    val aggregate = _stats.map { map ->
        AggregateLiveStats(
            totalSpeedBps = map.values.sumOf { it.totalSpeedBps },
            wifiSpeedBps = map.values.sumOf { it.wifiSpeedBps },
            cellularSpeedBps = map.values.sumOf { it.cellularSpeedBps },
            activeTransports = map.values.flatMap { it.activeTransports }.toSet(),
            downloadingCount = map.size,
        )
    }

    fun update(downloadId: Long, progress: EngineProgress) {
        _stats.update { it + (downloadId to progress) }
    }

    fun remove(downloadId: Long) {
        _stats.update { it - downloadId }
    }

    fun progressFor(downloadId: Long): EngineProgress? = _stats.value[downloadId]
}
