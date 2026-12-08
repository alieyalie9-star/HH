package com.dualnet.downloader.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dualnet.downloader.data.db.DownloadEntity
import com.dualnet.downloader.engine.DownloadMode
import com.dualnet.downloader.engine.EngineProgress
import com.dualnet.downloader.model.DownloadStatus
import com.dualnet.downloader.ui.theme.CellularAccent
import com.dualnet.downloader.ui.theme.DualAccent
import com.dualnet.downloader.ui.theme.StatusError
import com.dualnet.downloader.ui.theme.StatusSuccess
import com.dualnet.downloader.ui.theme.StatusWarning
import com.dualnet.downloader.ui.theme.WifiAccent
import com.dualnet.downloader.ui.util.Formats

@Composable
fun DownloadCard(
    entity: DownloadEntity,
    live: EngineProgress?,
    modifier: Modifier = Modifier,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val statusColor = when (entity.status) {
        DownloadStatus.DOWNLOADING -> DualAccent
        DownloadStatus.QUEUED -> StatusWarning
        DownloadStatus.PAUSED -> StatusWarning
        DownloadStatus.COMPLETED -> StatusSuccess
        DownloadStatus.FAILED -> StatusError
        DownloadStatus.CANCELED -> MaterialTheme.colorScheme.outline
    }
    val showProgress = entity.status == DownloadStatus.DOWNLOADING ||
        entity.status == DownloadStatus.QUEUED ||
        entity.status == DownloadStatus.PAUSED
    val fraction = when {
        entity.totalBytes > 0L -> entity.progressFraction
        live != null && live.totalBytes > 0L -> (live.downloadedBytes.toFloat() / live.totalBytes)
        else -> 0f
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(statusColor.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = iconForFile(entity.fileName, entity.mimeType),
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = entity.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = statusLabel(entity.status),
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "  •  ${sizeLabel(entity)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row {
                    when (entity.status) {
                        DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                            IconButton(onClick = onPause, enabled = entity.status == DownloadStatus.DOWNLOADING) {
                                Icon(
                                    Icons.Rounded.Pause,
                                    contentDescription = "توقف",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = onCancel) {
                                Icon(
                                    Icons.Rounded.Cancel,
                                    contentDescription = "لغو",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        DownloadStatus.PAUSED -> {
                            IconButton(onClick = onResume) {
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    contentDescription = "ادامه",
                                    tint = StatusSuccess,
                                )
                            }
                            IconButton(onClick = onCancel) {
                                Icon(
                                    Icons.Rounded.Cancel,
                                    contentDescription = "لغو",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        DownloadStatus.FAILED -> {
                            IconButton(onClick = onRetry) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = "تلاش دوباره",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            IconButton(onClick = onDelete) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "حذف",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        DownloadStatus.COMPLETED -> {
                            IconButton(onClick = onOpen) {
                                Icon(
                                    Icons.Rounded.OpenInNew,
                                    contentDescription = "باز کردن",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            IconButton(onClick = onDelete) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "حذف",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        DownloadStatus.CANCELED -> {
                            IconButton(onClick = onDelete) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "حذف",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (showProgress) {
                Spacer(Modifier.height(11.dp))
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(50)),
                    color = statusColor,
                    trackColor = statusColor.copy(alpha = 0.12f),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = Formats.percent(fraction),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (entity.totalBytes > 0L) {
                            Text(
                                text = "  ${Formats.bytes(entity.downloadedBytes)} از ${Formats.bytes(entity.totalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (entity.status == DownloadStatus.DOWNLOADING && live != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (live.wifiSpeedBps > 0.5) {
                                SpeedChip(live.wifiSpeedBps, WifiAccent)
                            }
                            if (live.cellularSpeedBps > 0.5) {
                                SpeedChip(live.cellularSpeedBps, CellularAccent)
                            }
                        }
                    }
                }
                if (live != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = when {
                                live.mode == DownloadMode.SINGLE_STREAM ->
                                    "تک‌اتصالی • ${Formats.speed(live.totalSpeedBps)}"
                                else ->
                                    "${live.segmentCount} قطعه • ${Formats.speed(live.totalSpeedBps)}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = " • باقی‌مانده ${Formats.eta(live.etaSeconds)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (entity.status == DownloadStatus.FAILED && !entity.errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = StatusError,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = entity.errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusError,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun CompactDownloadRow(
    entity: DownloadEntity,
    live: EngineProgress?,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                iconForFile(entity.fileName, entity.mimeType),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = entity.fileName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            val fraction = if (entity.totalBytes > 0L) entity.progressFraction else 0f
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(50)),
                color = DualAccent,
                trackColor = DualAccent.copy(alpha = 0.15f),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = Formats.percent(if (entity.totalBytes > 0L) entity.progressFraction else 0f),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = live?.let { Formats.speed(it.totalSpeedBps) } ?: statusLabel(entity.status),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

fun statusLabel(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> "در انتظار نوبت"
    DownloadStatus.DOWNLOADING -> "در حال دانلود"
    DownloadStatus.PAUSED -> "متوقف شده"
    DownloadStatus.COMPLETED -> "کامل شده"
    DownloadStatus.FAILED -> "ناموفق"
    DownloadStatus.CANCELED -> "لغو شده"
}

private fun sizeLabel(entity: DownloadEntity): String = when {
    entity.totalBytes > 0L -> Formats.bytes(entity.totalBytes)
    entity.downloadedBytes > 0L -> Formats.bytes(entity.downloadedBytes)
    else -> "حجم نامشخص"
}

private fun iconForFile(fileName: String, mimeType: String?): ImageVector {
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return when {
        extension == "apk" || mimeType?.contains("android.package") == true -> Icons.Rounded.Android
        extension in setOf("mp4", "mkv", "webm", "avi", "mov") || mimeType?.startsWith("video") == true ->
            Icons.Rounded.Movie
        extension in setOf("mp3", "m4a", "wav", "ogg") || mimeType?.startsWith("audio") == true ->
            Icons.Rounded.MusicNote
        extension in setOf("jpg", "jpeg", "png", "webp", "gif") || mimeType?.startsWith("image") == true ->
            Icons.Rounded.Image
        extension in setOf("pdf", "doc", "docx", "txt", "zip", "rar", "7z", "iso") ->
            Icons.Rounded.Description
        else -> Icons.Rounded.Description
    }
}
