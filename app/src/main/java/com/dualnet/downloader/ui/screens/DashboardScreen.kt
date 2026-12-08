package com.dualnet.downloader.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dualnet.downloader.AppContainer
import com.dualnet.downloader.data.db.DownloadEntity
import com.dualnet.downloader.model.TransportType
import com.dualnet.downloader.net.NetworkStatus
import com.dualnet.downloader.net.android.NetworkDiagnostics
import com.dualnet.downloader.ui.components.AddDownloadDialog
import com.dualnet.downloader.ui.components.DownloadCard
import com.dualnet.downloader.ui.components.SectionHeader
import com.dualnet.downloader.ui.components.SpeedHero
import com.dualnet.downloader.ui.components.StatTile
import com.dualnet.downloader.ui.components.StatusPill
import com.dualnet.downloader.ui.components.TransportCard
import com.dualnet.downloader.ui.components.WarningBanner
import com.dualnet.downloader.ui.theme.CellularAccent
import com.dualnet.downloader.ui.theme.StatusError
import com.dualnet.downloader.ui.theme.StatusSuccess
import com.dualnet.downloader.ui.theme.StatusWarning
import com.dualnet.downloader.ui.theme.WifiAccent
import com.dualnet.downloader.ui.util.Formats
import com.dualnet.downloader.ui.viewmodel.DashboardViewModel

@Composable
fun DashboardScreen(
    container: AppContainer,
    onSeeAllDownloads: () -> Unit,
) {
    val viewModel: DashboardViewModel = viewModel(factory = DashboardViewModel.factory(container))
    val active by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val allDownloads by viewModel.allDownloads.collectAsStateWithLifecycle()
    val live by viewModel.liveStats.collectAsStateWithLifecycle()
    val liveMap by viewModel.liveProgress.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val network by viewModel.networkStatus.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val checking by viewModel.checkingNetwork.collectAsStateWithLifecycle()

    val snackbarHost = remember { SnackbarHostState() }
    var showAddDialog by remember { mutableStateOf(false) }
    var showingAllActive by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbarHost.showSnackbar(it) }
    }

    val downloaded = active.sumOf { it.downloadedBytes }
    val knownTotal = active.sumOf { if (it.totalBytes > 0L) it.totalBytes else 0L }
    val remaining = if (knownTotal > 0L) (knownTotal - downloaded).coerceAtLeast(0L) else -1L
    val fraction = if (knownTotal > 0L) downloaded.toFloat() / knownTotal.toFloat() else 0f
    val eta = if (remaining > 0L && live.totalSpeedBps > 1.0) {
        (remaining / live.totalSpeedBps).toLong()
    } else {
        null
    }
    val modeLabel = when {
        live.activeTransports.size >= 2 -> "دانلود همزمان"
        live.activeTransports.size == 1 -> "یک شبکه فعال"
        active.isNotEmpty() -> "در انتظار شبکه"
        else -> "بی‌کار"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHost) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                text = { Text("دانلود جدید") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 15.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column {
                    Text(
                        text = "دانلودر دو شبکه",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "دانلود همزمان با وای‌فای و داده همراه",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SpeedHero(
                    totalSpeedBps = live.totalSpeedBps,
                    wifiSpeedBps = live.wifiSpeedBps,
                    cellularSpeedBps = live.cellularSpeedBps,
                    downloadedBytes = downloaded,
                    remainingBytes = remaining,
                    etaSeconds = eta,
                    progressFraction = fraction,
                    modeLabel = modeLabel,
                    activeTransports = live.activeTransports,
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TransportCard(
                        type = TransportType.WIFI,
                        available = network.wifiAvailable,
                        activeNow = TransportType.WIFI in live.activeTransports,
                        speedBps = live.wifiSpeedBps,
                        bytesTransferred = active.sumOf { it.wifiBytes },
                        modifier = Modifier.weight(1f),
                    )
                    TransportCard(
                        type = TransportType.CELLULAR,
                        available = network.cellularAvailable,
                        activeNow = TransportType.CELLULAR in live.activeTransports,
                        speedBps = live.cellularSpeedBps,
                        bytesTransferred = active.sumOf { it.cellularBytes },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            item {
                NetworkBanner(
                    status = network,
                    diagnostics = diagnostics,
                    checking = checking,
                    canCheck = allDownloads.isNotEmpty(),
                    onCheck = viewModel::checkSimultaneousNetworks,
                )
            }

            if (settings.cellularAllowed) {
                item {
                    WarningBanner(
                        message = "داده همراه برای دانلود فعال است. در صورت استفاده، اپراتور شما ممکن است هزینه محاسبه کند.",
                        tint = StatusWarning,
                        icon = Icons.Rounded.WarningAmber,
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(
                        icon = Icons.Rounded.DataUsage,
                        label = "دریافت‌شده",
                        value = Formats.bytes(downloaded),
                        modifier = Modifier.weight(1f),
                        tint = WifiAccent,
                    )
                    StatTile(
                        icon = Icons.Rounded.Storage,
                        label = "باقی‌مانده",
                        value = if (remaining >= 0L) Formats.bytes(remaining) else "نامشخص",
                        modifier = Modifier.weight(1f),
                        tint = CellularAccent,
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(
                        icon = Icons.Rounded.Download,
                        label = "دانلود فعال",
                        value = Formats.number(active.size.toLong()) + " مورد",
                        modifier = Modifier.weight(1f),
                        tint = MaterialTheme.colorScheme.tertiary,
                    )
                    StatTile(
                        icon = Icons.Rounded.Timer,
                        label = "زمان تقریبی",
                        value = Formats.eta(eta),
                        modifier = Modifier.weight(1f),
                        tint = StatusWarning,
                    )
                }
            }

            item {
                SectionHeader(
                    title = "دانلودهای در جریان",
                    actionLabel = if (active.size > 3) "همه" else null,
                    onAction = {
                        if (active.size > 3) onSeeAllDownloads() else showingAllActive = true
                    },
                )
            }

            if (active.isEmpty()) {
                item {
                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Text(
                                "دانلود فعالی وجود ندارد",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "برای شروع، از دکمه «دانلود جدید» یک آدرس فایل اضافه کنید.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                val visible = if (showingAllActive) active else active.take(3)
                visible.forEach { entity ->
                    item(key = "active_${entity.id}") {
                        DownloadCard(
                            entity = entity,
                            live = liveMap[entity.id],
                            onPause = { viewModel.pause(entity.id) },
                            onResume = { viewModel.resume(entity.id) },
                            onCancel = { viewModel.cancel(entity.id) },
                            onRetry = { viewModel.retry(entity.id) },
                            onOpen = onSeeAllDownloads,
                            onDelete = { viewModel.delete(entity.id) },
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddDownloadDialog(
            cellularEnabled = settings.cellularAllowed,
            onDismiss = { showAddDialog = false },
            onAdd = { url ->
                viewModel.addDownload(url)
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun NetworkBanner(
    status: NetworkStatus,
    diagnostics: NetworkDiagnostics?,
    checking: Boolean,
    canCheck: Boolean,
    onCheck: () -> Unit,
) {
    val bothConnected = status.wifiAvailable && status.cellularAvailable
    val verified = diagnostics?.bothReachable == true
    val (tint, icon, title, message) = when {
        bothConnected && verified -> BannerContent(
            StatusSuccess,
            Icons.Rounded.CheckCircle,
            "دانلود همزمان تأیید شد",
            "هر دو مسیر شبکه در همان لحظه به سرور دسترسی داشتند (وای‌فای ${Formats.number(diagnostics?.wifi?.latencyMs ?: 0L)}ms، همراه ${Formats.number(diagnostics?.cellular?.latencyMs ?: 0L)}ms).",
        )

        bothConnected -> BannerContent(
            MaterialTheme.colorScheme.primary,
            Icons.Rounded.NetworkCheck,
            "دو شبکه متصل است",
            "وای‌فای و داده همراه هر دو در دسترس‌اند. با بررسی همزمانی مطمئن شوید دستگاه اجازه استفاده هم‌زمان را می‌دهد.",
        )

        status.wifiAvailable -> BannerContent(
            MaterialTheme.colorScheme.primary,
            Icons.Rounded.NetworkCheck,
            "فقط وای‌فای در دسترس است",
            "دانلود با وای‌فای انجام می‌شود. برای سرعت بیشتر، در تنظیمات دانلود همزمان با داده همراه را فعال کنید.",
        )

        status.cellularAvailable -> BannerContent(
            StatusWarning,
            Icons.Rounded.WarningAmber,
            "فقط داده همراه در دسترس است",
            "دانلود از داده همراه استفاده می‌کند و ممکن است هزینه داشته باشد.",
        )

        else -> BannerContent(
            StatusError,
            Icons.Rounded.ErrorOutline,
            "اتصال شبکه قطع است",
            "پس از وصل شدن شبکه، دانلودهای در صف به‌صورت خودکار ادامه پیدا می‌کنند.",
        )
    }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                if (bothConnected && !verified) {
                    StatusPill("نیازمند بررسی", StatusWarning)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!status.note.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = status.note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (canCheck) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onCheck, enabled = !checking) {
                        if (checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("بررسی همزمانی شبکه")
                    }
                }
            }
        }
    }
}

private data class BannerContent(
    val tint: androidx.compose.ui.graphics.Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: String,
    val message: String,
)
