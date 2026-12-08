package com.dualnet.downloader.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dualnet.downloader.model.TransportType
import com.dualnet.downloader.ui.theme.CellularAccent
import com.dualnet.downloader.ui.theme.WifiAccent
import com.dualnet.downloader.ui.util.Formats

@Composable
fun SpeedHero(
    totalSpeedBps: Double,
    wifiSpeedBps: Double,
    cellularSpeedBps: Double,
    downloadedBytes: Long,
    remainingBytes: Long,
    etaSeconds: Long?,
    progressFraction: Float,
    modeLabel: String,
    activeTransports: Set<TransportType>,
    modifier: Modifier = Modifier,
) {
    val gradient = Brush.linearGradient(
        colors = listOf(
            Color(0xFF14213D),
            Color(0xFF1B3A6B),
            Color(0xFF232A5C),
        ),
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(gradient),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = Color(0xFF8CC2FF),
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "سرعت کل دانلود",
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White.copy(alpha = 0.82f),
                )
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.12f))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = modeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.86f),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = totalSpeedBps.let { if (it > 0.5) Formats.speed(it) else "۰ B/ث" },
                    style = MaterialTheme.typography.displaySmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroSpeedChip(
                    label = "وای‌فای",
                    value = Formats.speed(wifiSpeedBps),
                    color = WifiAccent,
                    active = TransportType.WIFI in activeTransports,
                )
                HeroSpeedChip(
                    label = "داده همراه",
                    value = Formats.speed(cellularSpeedBps),
                    color = CellularAccent,
                    active = TransportType.CELLULAR in activeTransports,
                )
            }

            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { progressFraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(50)),
                color = Color(0xFF7DB2FF),
                trackColor = Color.White.copy(alpha = 0.16f),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                HeroStat("دریافت‌شده", Formats.bytes(downloadedBytes))
                HeroStat("باقیمانده", if (remainingBytes >= 0) Formats.bytes(remainingBytes) else "نامشخص")
                HeroStat("زمان تقریبی", Formats.eta(etaSeconds))
            }
        }
    }
}

@Composable
private fun HeroSpeedChip(
    label: String,
    value: String,
    color: Color,
    active: Boolean,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = if (active) 0.16f else 0.07f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(RoundedCornerShape(50))
                .background(if (active) color else Color.White.copy(alpha = 0.25f)),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "$label  $value",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = if (active) 0.95f else 0.6f),
        )
    }
}

@Composable
private fun HeroStat(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.6f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = Color.White.copy(alpha = 0.95f),
        )
    }
}
