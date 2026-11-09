package com.hushbox.app.ui

import android.content.pm.ApplicationInfo
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.hushbox.app.R
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.launch

private data class DebugTab(val labelRes: Int, val icon: ImageVector)

private val DEBUG_TABS = listOf(
    DebugTab(R.string.debug_tab_notifications, Icons.Filled.Notifications),
    DebugTab(R.string.debug_tab_weights, Icons.Filled.Tune),
)

/**
 * Экран «Отладка» — две вкладки: лента уведомлений со score/reasons и живой инспектор
 * весов персонализации. Пункт drawer виден только в debug-сборке ([BuildConfig.DEBUG]).
 * Экспорт истории в XML — иконка Save в TopAppBar на вкладке «Уведомления», слева от
 * индикатора обработки.
 */
@Composable
fun DebugScreen(
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
    debugViewModel: DebugNotificationsViewModel = hiltViewModel(),
    weightsViewModel: DebugWeightsViewModel = hiltViewModel(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val pagerState = rememberPagerState(pageCount = { DEBUG_TABS.size })
    val coroutineScope = rememberCoroutineScope()
    // Фильтр ленты живёт здесь, а не внутри страницы pager'а: без beyondBoundsPageCount
    // соседняя вкладка выходит из композиции и remember внутри неё сбрасывался бы.
    var notificationsQuery by remember { mutableStateOf("") }
    var notificationsPackage by remember { mutableStateOf<String?>(null) }

    val exportState by debugViewModel.historyExportState.collectAsState()
    val context = LocalContext.current
    val exportSuccessMessage = stringResource(R.string.debug_export_history_success)
    val exportErrorMessage = stringResource(R.string.debug_export_history_error)

    LaunchedEffect(exportState) {
        when (exportState) {
            AsyncOpState.SUCCESS -> {
                runTimedSnackbar(snackbarHostState, context, exportSuccessMessage)
                debugViewModel.resetHistoryExportState()
            }
            AsyncOpState.ERROR -> {
                runTimedSnackbar(snackbarHostState, context, exportErrorMessage)
                debugViewModel.resetHistoryExportState()
            }
            else -> Unit
        }
    }

    ScreenScaffold(
        title = stringResource(R.string.screen_debug),
        onMenuClick = onMenuClick,
        snackbarHost = { HushboxSnackbarHost(snackbarHostState) },
        actions = {
            // Только на вкладке «Уведомления» и только в debug-сборке.
            if (com.hushbox.app.BuildConfig.DEBUG && pagerState.currentPage == 0) {
                IconButton(
                    onClick = { debugViewModel.exportHistoryDump() },
                    enabled = exportState != AsyncOpState.IN_PROGRESS,
                ) {
                    Icon(
                        Icons.Filled.Save,
                        contentDescription = stringResource(R.string.debug_export_history_action),
                    )
                }
            }
        },
    ) { paddingValues ->
        Column(modifier = modifier.fillMaxSize().padding(paddingValues)) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                userScrollEnabled = false,
            ) { page ->
                when (page) {
                    0 -> DebugNotificationsPane(
                        viewModel = debugViewModel,
                        query = notificationsQuery,
                        onQueryChange = { notificationsQuery = it },
                        selectedPackage = notificationsPackage,
                        onPackageSelected = { notificationsPackage = it },
                    )
                    else -> DebugWeightsPane(
                        viewModel = weightsViewModel,
                        snackbarHostState = snackbarHostState,
                    )
                }
            }
            // windowInsets = 0 — ScreenScaffold уже зарезервировал нижний системный отступ.
            NavigationBar(windowInsets = WindowInsets(0, 0, 0, 0)) {
                DEBUG_TABS.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = pagerState.currentPage == index,
                        onClick = { coroutineScope.launch { pagerState.animateScrollToPage(index) } },
                        icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                        label = { Text(stringResource(tab.labelRes)) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DebugNotificationsPane(
    viewModel: DebugNotificationsViewModel,
    query: String,
    onQueryChange: (String) -> Unit,
    selectedPackage: String?,
    onPackageSelected: (String?) -> Unit,
) {
    val notificationsState by viewModel.debugNotifications.collectAsState()
    val notifications = notificationsState.valueOrNull().orEmpty()
    val isLoading = notificationsState is LoadState.Loading
    val distinctPackages by viewModel.availableHistoryPackages.collectAsState()
    val listState = rememberLazyListState()

    val filteredNotifications = remember(notifications, query, selectedPackage) {
        DebugNotificationsViewModel.filterDebugNotifications(notifications, query, selectedPackage)
    }

    FilterScrollResetEffect(
        listState = listState,
        query = query,
        selectedPackage = selectedPackage,
        itemCount = { filteredNotifications.size },
    )

    // Когда уведомлений за окно отладки нет вовсе (независимо от фильтра — фильтровать всё равно
    // нечего), строку фильтра тоже прячем и центрируем заглушку по всему экрану, а не только в
    // области под фильтром.
    val isBaseEmpty = !isLoading && notifications.isEmpty()

    Box(modifier = Modifier.fillMaxSize()) {
        if (isBaseEmpty) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(text = stringResource(R.string.tab_empty_all), icon = Icons.Filled.BugReport)
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                NotificationFilterBar(
                    query = query,
                    onQueryChange = onQueryChange,
                    availableApps = distinctPackages,
                    selectedPackage = selectedPackage,
                    onPackageSelected = onPackageSelected,
                )

                Surface(modifier = Modifier.weight(1f)) {
                    if (isLoading) {
                        Box(modifier = Modifier.fillMaxSize())
                    } else if (filteredNotifications.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyState(text = stringResource(R.string.tab_empty_all), icon = Icons.Filled.BugReport)
                        }
                    } else {
                        LazyColumn(state = listState, contentPadding = PaddingValues(all = 8.dp)) {
                            items(items = filteredNotifications, key = { item -> item.notification.id }) { item ->
                                NotificationRow(item)
                            }
                        }
                    }
                }
            }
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
                        text = item.resolvedTitle(
                            hiddenBySystem = stringResource(R.string.notification_title_hidden_by_system),
                            noTitle = stringResource(R.string.notification_no_title),
                        ),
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
