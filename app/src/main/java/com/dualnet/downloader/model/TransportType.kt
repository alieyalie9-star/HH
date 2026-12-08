package com.dualnet.downloader.model

/** The two physical network paths the downloader can use. */
enum class TransportType {
    WIFI,
    CELLULAR,
}

/** Which transports the user allows the engine to use. */
enum class ConnectionMode(val usesCellular: Boolean) {
    WIFI_ONLY(false),
    WIFI_CELLULAR(true),
}

/** How download connections are distributed over the available transports. */
enum class AllocationMode {
    /** Split connections by measured throughput. */
    DYNAMIC,

    /** Split connections using the user supplied Wi-Fi share. */
    MANUAL,
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELED,
    ;

    val isActive: Boolean
        get() = this == QUEUED || this == DOWNLOADING
}
