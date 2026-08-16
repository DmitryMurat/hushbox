package com.hushbox.app.ui

import android.content.pm.ApplicationInfo
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.hushbox.app.R
import com.hushbox.app.debug.NotificationRawDumper
import com.hushbox.app.notification.Priority

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugScreen(
    modifier: Modifier = Modifier,
    viewModel: NotificationFeedViewModel = hiltViewModel(),
) {
    val notificationsState by viewModel.debugNotifications.collectAsState()
    val notifications = notificationsState.valueOrNull().orEmpty()
    val isLoading = notificationsState is LoadState.Loading
    val distinctPackages by viewModel.availableHistoryPackages.collectAsState()
    var query by remember { mutableStateOf("") }
    var selectedPackage by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    val filteredNotifications = remember(notifications, query, selectedPackage) {
        NotificationFeedViewModel.filterDebugNotifications(notifications, query, selectedPackage)
    }

    rememberFilterScrollReset(
        listState = listState,
        query = query,
        selectedPackage = selectedPackage,
        itemCount = { filteredNotifications.size },
    )

    // Когда уведомлений за окно отладки нет вовсе (независимо от фильтра — фильтровать всё равно
    // нечего), строку фильтра тоже прячем и центрируем заглушку по всему экрану, а не только в
    // области под фильтром.
    val isBaseEmpty = !isLoading && notifications.isEmpty()

    Box(modifier = modifier.fillMaxSize()) {
        if (isBaseEmpty) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(text = stringResource(R.string.debug_no_notifications), icon = Icons.Filled.BugReport)
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                NotificationFilterBar(
                    query = query,
                    onQueryChange = { query = it },
                    availableApps = distinctPackages,
                    selectedPackage = selectedPackage,
                    onPackageSelected = { selectedPackage = it },
                )

                Surface(modifier = Modifier.weight(1f)) {
                    if (isLoading) {
                        Box(modifier = Modifier.fillMaxSize())
                    } else if (filteredNotifications.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyState(text = stringResource(R.string.debug_no_notifications), icon = Icons.Filled.BugReport)
                        }
                    } else {
                        LazyColumn(state = listState, contentPadding = PaddingValues(all = 8.dp)) {
                            items(items = filteredNotifications, key = { item -> item.notification.id }) { item ->
                                NotificationRow(item)
                            }
                        }
                    }
                }

                ExportHistoryButton(viewModel)
            }
        }
    }
}

/**
 * Разовый экспорт уже накопленной в БД истории (пакет/канал/заголовок/текст/время) в
 * незашифрованный XML-файл на внешнем хранилище приложения (см. [NotificationRawDumper]) —
 * чтобы вытащить его `adb pull` без расшифровки основной (SQLCipher) БД, для разбора
 * применимости персонализации по отправителю на реальных уведомлениях конкретных приложений.
 * Показывается только в debug-сборке. Успех/ошибка — снекбар, тот же паттерн, что и у отправки
 * обратной связи (см. [FeedbackScreen]).
 */
@Composable
private fun ExportHistoryButton(viewModel: NotificationFeedViewModel) {
    if (!com.hushbox.app.BuildConfig.DEBUG) return

    val exportState by viewModel.historyExportState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val successMessage = stringResource(R.string.debug_export_history_success)
    val errorMessage = stringResource(R.string.debug_export_history_error)

    LaunchedEffect(exportState) {
        when (exportState) {
            HistoryExportState.EXPORTED -> {
                snackbarHostState.showSnackbar(successMessage)
                viewModel.resetHistoryExportState()
            }
            HistoryExportState.ERROR -> {
                snackbarHostState.showSnackbar(errorMessage)
                viewModel.resetHistoryExportState()
            }
            else -> Unit
        }
    }

    Box {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            androidx.compose.material3.Button(
                onClick = { viewModel.exportHistoryDump() },
                enabled = exportState != HistoryExportState.EXPORTING,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.debug_export_history_action))
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        ) { data ->
            Snackbar { Text(data.visuals.message) }
        }
    }
}

@Composable
private fun NotificationRow(item: NotificationListItem) {
    val notification = item.notification
    val postedAtText = remember(notification.postedAt) {
        DateFormat.format("dd.MM.yyyy HH:mm:ss", notification.postedAt).toString()
    }
    val context = LocalContext.current
    val (iconBitmap, _) = rememberAppIcon(notification.packageName)

    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                AppIconImage(icon = iconBitmap, size = 40.dp)
                Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(
                        text = notification.title ?: stringResource(R.string.notification_no_title),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(text = notification.text ?: stringResource(R.string.notification_no_text), style = MaterialTheme.typography.bodyMedium)
                }
            }
            HorizontalDivider(modifier = Modifier.padding(top = 12.dp, bottom = 12.dp))
            Text(
                text = stringResource(R.string.debug_package, notification.packageName),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = stringResource(R.string.debug_category, item.appCategory.categoryLabel(context)),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = stringResource(R.string.debug_channel, item.channelId ?: stringResource(R.string.debug_channel_unknown)),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.debug_posted_at, postedAtText),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = stringResource(
                    R.string.debug_notification_category,
                    item.notificationCategory ?: stringResource(R.string.debug_channel_unknown),
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            val postScoreText = notification.score.format()
            // scoreAfter — исторический снимок веса сразу после последней реакции пользователя на
            // именно это уведомление (open/dismiss, перенос IMPORTANT/LOW); currentScore — запасной
            // вариант живым пересчётом "сейчас", пока у уведомления ещё не было ни одной реакции.
            val currentScoreText = (notification.scoreAfter ?: item.currentScore)?.format()
            Text(
                text = if (currentScoreText != null && currentScoreText != postScoreText) {
                    stringResource(R.string.debug_score_before_after, postScoreText, currentScoreText)
                } else {
                    stringResource(R.string.debug_score_at_post, postScoreText)
                },
                style = MaterialTheme.typography.bodySmall,
            )
            if (item.affinityConfidence != null && item.affinityConfidence > 0.0) {
                Text(
                    text = stringResource(R.string.debug_confidence, (item.affinityConfidence * 100).toInt()),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (item.removalReasonLabel != null) {
                Text(
                    text = stringResource(R.string.debug_action, item.removalReasonLabel),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item.reasons.forEach { reason ->
                Text(text = reason, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                text = stringResource(
                    R.string.debug_classification,
                    if (notification.isWhitelisted) {
                        stringResource(R.string.debug_classification_whitelist)
                    } else if (notification.isBlacklisted) {
                        stringResource(R.string.debug_classification_blacklist)
                    } else {
                        stringResource(item.priority.tabLabelRes())
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun Priority.tabLabelRes(): Int = when (this) {
    Priority.CRITICAL -> R.string.tab_critical
    Priority.IMPORTANT -> R.string.tab_important
    Priority.LOW -> R.string.tab_low
    Priority.SYSTEM -> R.string.tab_system
}

private fun Int?.categoryLabel(context: android.content.Context): String = when (this) {
    null -> context.getString(R.string.debug_category_unknown)
    ApplicationInfo.CATEGORY_UNDEFINED -> context.getString(R.string.debug_category_undefined)
    ApplicationInfo.CATEGORY_GAME -> context.getString(R.string.debug_category_game)
    ApplicationInfo.CATEGORY_AUDIO -> context.getString(R.string.debug_category_audio)
    ApplicationInfo.CATEGORY_VIDEO -> context.getString(R.string.debug_category_video)
    ApplicationInfo.CATEGORY_IMAGE -> context.getString(R.string.debug_category_image)
    ApplicationInfo.CATEGORY_SOCIAL -> context.getString(R.string.debug_category_social)
    ApplicationInfo.CATEGORY_NEWS -> context.getString(R.string.debug_category_news)
    ApplicationInfo.CATEGORY_MAPS -> context.getString(R.string.debug_category_maps)
    ApplicationInfo.CATEGORY_PRODUCTIVITY -> context.getString(R.string.debug_category_productivity)
    ApplicationInfo.CATEGORY_ACCESSIBILITY -> context.getString(R.string.debug_category_accessibility)
    else -> context.getString(R.string.debug_category_other, this)
}

private fun Double?.format(): String = if (this == null) "—" else "%.2f".format(this)
