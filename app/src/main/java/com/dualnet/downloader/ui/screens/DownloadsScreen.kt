package com.dualnet.downloader.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dualnet.downloader.AppContainer
import com.dualnet.downloader.data.AppSettings
import com.dualnet.downloader.ui.components.AddDownloadDialog
import com.dualnet.downloader.ui.components.DownloadCard
import com.dualnet.downloader.ui.components.EmptyState
import com.dualnet.downloader.ui.util.Formats
import com.dualnet.downloader.ui.viewmodel.DownloadFilter
import com.dualnet.downloader.ui.viewmodel.DownloadsViewModel

@Composable
fun DownloadsScreen(container: AppContainer) {
    val context = LocalContext.current
    val viewModel: DownloadsViewModel = viewModel(
        factory = DownloadsViewModel.factory(container, context),
    )
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val liveMap by viewModel.liveProgress.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val appSettings by container.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = AppSettings())
    val snackbarHost = remember { SnackbarHostState() }
    var showAddDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbarHost.showSnackbar(it) }
    }

    val filtered = remember(downloads, filter) {
        downloads.filter { filter.matches(it.status) }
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 15.dp)) {
                Text(
                    text = "دانلودها",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "${Formats.number(downloads.size.toLong())} فایل ثبت شده",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DownloadFilter.entries.toList()) { item ->
                        FilterChip(
                            selected = filter == item,
                            onClick = { viewModel.setFilter(item) },
                            label = { Text(item.label) },
                            leadingIcon = if (filter == item) {
                                { Icon(Icons.Rounded.Check, contentDescription = null) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (filtered.isEmpty()) {
                    item {
                        EmptyState(
                            icon = Icons.Rounded.FileDownload,
                            title = if (downloads.isEmpty()) "هنوز دانلودی ندارید" else "موردی در این دسته نیست",
                            message = if (downloads.isEmpty()) {
                                "با دکمه «دانلود جدید» یک آدرس فایل اضافه کنید."
                            } else {
                                "دسته دیگری را انتخاب کنید."
                            },
                        )
                    }
                }
                items(filtered, key = { it.id }) { entity ->
                    DownloadCard(
                        entity = entity,
                        live = liveMap[entity.id],
                        onPause = { viewModel.pause(entity.id) },
                        onResume = { viewModel.resume(entity.id) },
                        onCancel = { viewModel.cancel(entity.id) },
                        onRetry = { viewModel.retry(entity.id) },
                        onOpen = { viewModel.open(entity.id) },
                        onDelete = { viewModel.delete(entity.id) },
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddDownloadDialog(
            cellularEnabled = appSettings.cellularAllowed,
            onDismiss = { showAddDialog = false },
            onAdd = { url ->
                viewModel.addDownload(url)
                showAddDialog = false
            },
        )
    }
}
