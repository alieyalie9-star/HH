package com.dualnet.downloader.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.dualnet.downloader.model.AllocationMode
import com.dualnet.downloader.model.ConnectionMode
import com.dualnet.downloader.model.ThemeMode
import com.dualnet.downloader.ui.components.WarningBanner
import com.dualnet.downloader.ui.theme.StatusWarning
import com.dualnet.downloader.ui.util.Formats
import com.dualnet.downloader.ui.viewmodel.SettingsViewModel
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(container: AppContainer) {
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var showCellularDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 15.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                Text(
                    text = "تنظیمات",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "رفتار دانلود، شبکه و ظاهر برنامه",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SettingsCard(
                title = "حالت اتصال",
                subtitle = "وای‌فای تنها یا وای‌فای همراه با داده همراه",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.connectionMode == ConnectionMode.WIFI_ONLY,
                        onClick = { viewModel.setConnectionMode(ConnectionMode.WIFI_ONLY) },
                        label = { Text("وای‌فای تنها") },
                        leadingIcon = if (settings.connectionMode == ConnectionMode.WIFI_ONLY) {
                            { Icon(Icons.Rounded.Check, contentDescription = null) }
                        } else {
                            null
                        },
                    )
                    FilterChip(
                        selected = settings.connectionMode == ConnectionMode.WIFI_CELLULAR,
                        onClick = {
                            if (settings.cellularConsent) {
                                viewModel.setConnectionMode(ConnectionMode.WIFI_CELLULAR)
                            } else {
                                showCellularDialog = true
                            }
                        },
                        label = { Text("وای‌فای + داده همراه") },
                        leadingIcon = if (settings.connectionMode == ConnectionMode.WIFI_CELLULAR) {
                            { Icon(Icons.Rounded.Check, contentDescription = null) }
                        } else {
                            null
                        },
                    )
                }
                Spacer(Modifier.height(10.dp))
                WarningBanner(
                    message = "داده همراه فقط زمانی استفاده می‌شود که خودتان آن را فعال کرده باشید. استفاده از داده همراه ممکن است هزینه ایجاد کند.",
                    tint = StatusWarning,
                    icon = Icons.Rounded.WarningAmber,
                )
            }
        }

        item {
            SettingsCard(
                title = "اجازه داده همراه",
                subtitle = "با غیرفعال کردن، دانلودها فقط از وای‌فای استفاده می‌کنند",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (settings.cellularConsent) "فعال است" else "غیرفعال است",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.cellularConsent,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                showCellularDialog = true
                            } else {
                                viewModel.disableCellular()
                            }
                        },
                    )
                }
            }
        }

        item {
            SettingsCard(
                title = "حداکثر اتصال همزمان",
                subtitle = "تعداد کل اتصال‌های HTTP که بین شبکه‌ها تقسیم می‌شود",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Slider(
                        value = settings.maxConnections.toFloat(),
                        onValueChange = { viewModel.setMaxConnections(it.roundToInt()) },
                        valueRange = 2f..16f,
                        steps = 13,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = Formats.number(settings.maxConnections.toLong()),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        item {
            SettingsCard(
                title = "حداکثر دانلود همزمان",
                subtitle = "چند فایل می‌توانند هم‌زمان دانلود شوند",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Slider(
                        value = settings.maxConcurrentDownloads.toFloat(),
                        onValueChange = { viewModel.setMaxConcurrentDownloads(it.roundToInt()) },
                        valueRange = 1f..5f,
                        steps = 3,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = Formats.number(settings.maxConcurrentDownloads.toLong()),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        item {
            SettingsCard(
                title = "تقسیم ارتباط",
                subtitle = "هوشمند بر اساس سرعت اندازه‌گیری‌شده، یا دستی",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.allocationMode == AllocationMode.DYNAMIC,
                        onClick = { viewModel.setAllocationMode(AllocationMode.DYNAMIC) },
                        label = { Text("هوشمند (خودکار)") },
                    )
                    FilterChip(
                        selected = settings.allocationMode == AllocationMode.MANUAL,
                        onClick = { viewModel.setAllocationMode(AllocationMode.MANUAL) },
                        label = { Text("دستی") },
                    )
                }
                if (settings.allocationMode == AllocationMode.MANUAL) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "سهم وای‌فای: ${Formats.number(settings.manualWifiConnections.toLong())} از ${Formats.number(settings.maxConnections.toLong())} اتصال",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = settings.manualWifiConnections
                            .coerceAtMost(settings.maxConnections - 1)
                            .toFloat(),
                        onValueChange = { viewModel.setManualWifiConnections(it.roundToInt()) },
                        valueRange = 1f..(settings.maxConnections - 1).coerceAtLeast(1).toFloat(),
                        steps = (settings.maxConnections - 3).coerceAtLeast(0),
                    )
                }
            }
        }

        item {
            SettingsCard(title = "ظاهر برنامه") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = {
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> "سیستم"
                                        ThemeMode.LIGHT -> "روشن"
                                        ThemeMode.DARK -> "تیره"
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }

        item {
            SettingsCard(
                title = "اطلاع‌رسانی",
                subtitle = "نمایش اعلان پایان دانلود و خطاها",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "اعلان‌ها",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.notificationsEnabled,
                        onCheckedChange = viewModel::setNotificationsEnabled,
                    )
                }
            }
        }

        item {
            SettingsCard(
                title = "درباره محدودیت‌ها",
                subtitle = "دانلودر دو شبکه، نسخه ۱٫۰٫۰",
            ) {
                Text(
                    text = "این برنامه فقط دانلودهای خودش را مدیریت می‌کند و ترافیک کل دستگاه را ترکیب نمی‌کند (بدون VPN). " +
                        "بسیاری از گوشی‌ها، اپراتورها یا سرویس‌دهنده‌ها اجازه استفاده هم‌زمان دو شبکه را نمی‌دهند؛ " +
                        "در این حالت برنامه به‌صورت شفاف به دانلود تک‌شبکه‌ای برمی‌گردد و هرگز ادعا نمی‌کند داده از دو شبکه رد می‌شود. " +
                        "سرور فایل هم باید از درخواست‌های HTTP Range پشتیبانی کند تا تقسیم فایل ممکن باشد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showCellularDialog) {
        AlertDialog(
            onDismissRequest = { showCellularDialog = false },
            title = { Text("استفاده از داده همراه") },
            text = {
                Text(
                    "با فعال کردن این گزینه، دانلودهای شما هم‌زمان از داده همراه استفاده می‌کنند. " +
                        "اگر طرح داده شما محدود است یا در حالت رومینگ هستید، ممکن است هزینه ایجاد شود. " +
                        "می‌توانید هر زمان از همین صفحه آن را غیرفعال کنید.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCellularDialog = false
                        viewModel.enableCellular()
                    },
                ) {
                    Text("می‌پذیرم و فعال می‌کنم")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCellularDialog = false }) { Text("انصراف") }
            },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}
