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
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dualnet.downloader.model.TransportType
import com.dualnet.downloader.ui.theme.CellularAccent
import com.dualnet.downloader.ui.theme.WifiAccent
import com.dualnet.downloader.ui.util.Formats

@Composable
fun TransportCard(
    type: TransportType,
    available: Boolean,
    activeNow: Boolean,
    speedBps: Double,
    bytesTransferred: Long,
    modifier: Modifier = Modifier,
) {
    val accent = if (type == TransportType.WIFI) WifiAccent else CellularAccent
    val title = if (type == TransportType.WIFI) "وای‌فای" else "داده همراه"
    val statusText = when {
        !available -> "متصل نیست"
        activeNow -> "در حال دانلود"
        else -> "آماده"
    }
    val borderColor = when {
        activeNow -> accent.copy(alpha = 0.55f)
        available -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
    }

    Card(
        modifier = modifier.alpha(if (available) 1f else 0.55f),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (type == TransportType.WIFI) {
                            Icons.Rounded.Wifi
                        } else {
                            Icons.Rounded.SignalCellularAlt
                        },
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (activeNow) accent else MaterialTheme.colorScheme.outline),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column {
                    Text(
                        text = Formats.speed(speedBps),
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (activeNow) accent else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "دریافت‌شده: ${Formats.bytes(bytesTransferred)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ActivityBars(
                    active = activeNow,
                    color = accent,
                    modifier = Modifier.padding(bottom = 4.dp),
                    barCount = 9,
                )
            }
        }
    }
}

@Composable
fun TransportMiniRow(
    type: TransportType,
    available: Boolean,
    speedBps: Double,
    modifier: Modifier = Modifier,
) {
    val accent = if (type == TransportType.WIFI) WifiAccent else CellularAccent
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = if (available) 0.16f else 0.07f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (type == TransportType.WIFI) {
                    Icons.Rounded.Wifi
                } else {
                    Icons.Rounded.SignalCellularAlt
                },
                contentDescription = null,
                tint = if (available) accent else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(13.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (type == TransportType.WIFI) "وای‌فای" else "همراه",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = if (speedBps > 0.5) Formats.speed(speedBps) else "—",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = if (speedBps > 0.5) accent else MaterialTheme.colorScheme.outline,
        )
    }
}

@Composable
fun SpeedChip(speedBps: Double, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(color.copy(alpha = 0.18f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = Formats.speed(speedBps),
            style = MaterialTheme.typography.labelMedium,
            color = color,
        )
    }
}
