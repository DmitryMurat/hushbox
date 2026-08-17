package com.hushbox.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.hushbox.app.R
import com.hushbox.app.permission.ExactAlarmPermission
import com.hushbox.app.permission.ExactAlarmPermissionDialog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Полный список уведомлений (все приоритеты, включая прочитанные) с фильтром по приложению
 * и поиском по тексту — в отличие от вкладок MainScreen, не ограничен одним приоритетом.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val pagedItems = viewModel.historyItems.collectAsLazyPagingItems()
    val distinctPackages by viewModel.availableHistoryPackages.collectAsState()
    val hasHistory by viewModel.hasHistory.collectAsState()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var selectedPackage by remember { mutableStateOf<String?>(null) }
    var snoozeDialogItem by remember { mutableStateOf<NotificationListItem?>(null) }
    var showExactAlarmPermissionDialog by remember { mutableStateOf(false) }
    val snoozeRemovedMessage = stringResource(R.string.msg_snooze_removed)
    val snoozeSetMessage = stringResource(R.string.msg_snooze_set)
    val undoLabel = stringResource(R.string.action_undo)
    val listState = rememberLazyListState()

    LaunchedEffect(query) { viewModel.setHistoryQuery(query) }
    LaunchedEffect(selectedPackage) { viewModel.setHistoryPackage(selectedPackage) }
    FilterScrollResetEffect(
        listState = listState,
        query = query,
        selectedPackage = selectedPackage,
        itemCount = { pagedItems.itemCount },
        awaitData = {
            snapshotFlow { pagedItems.loadState.refresh }.first { it is LoadState.Loading }
            snapshotFlow { pagedItems.loadState.refresh }.first { it !is LoadState.Loading }
        },
    )

    // Когда истории нет вовсе (независимо от фильтра — фильтровать всё равно нечего), строку
    // фильтра тоже прячем и центрируем заглушку по всему экрану, а не только в области под фильтром.
    // Источник истины — прямой флоу из БД ([HistoryViewModel.hasHistory]), а не состояние
    // пейджинга: оно приходит быстрее и не мигает фильтром перед заглушкой. Пока ответ БД не пришёл
    // (null), фильтр/заглушку вообще не рисуем — рисовать нечего.
    when (hasHistory) {
        null -> Unit
        false -> {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(text = stringResource(R.string.history_empty), icon = Icons.Filled.History)
            }
        }
        true -> {
            Column(modifier = modifier.fillMaxSize()) {
                NotificationFilterBar(
                    query = query,
                    onQueryChange = { query = it },
                    availableApps = distinctPackages,
                    selectedPackage = selectedPackage,
                    onPackageSelected = { selectedPackage = it },
                )

                NotificationCardPagingList(
                    items = pagedItems,
                    emptyStateText = stringResource(R.string.nothing_found),
                    emptyStateIcon = Icons.Filled.History,
                    modifier = Modifier.weight(1f),
                    listState = listState,
                    showReclassifyAction = false,
                    showListStatusIcon = true,
                    showUnreadIndicator = false,
                    snackbarHostState = snackbarHostState,
                    onCardClick = { viewModel.markRead(it) },
                    onReclassify = { item, priority -> viewModel.correctPriority(item, priority) },
                    onRevert = { viewModel.revertCorrection(it) },
                    onDelete = { viewModel.delete(it) },
                    onRestore = { viewModel.restore(it) },
                    onAddToFavorites = { viewModel.addToFavorites(it) },
                    onRemoveFromFavorites = { viewModel.removeFromFavorites(it) },
                    onSnooze = { item ->
                        if (item.notification.snoozedUntil != null || ExactAlarmPermission.isGranted(context)) {
                            snoozeDialogItem = item
                        } else {
                            showExactAlarmPermissionDialog = true
                        }
                    },
                )
            }
        }
    }

    snoozeDialogItem?.let { item ->
        SnoozeDialog(
            existingSnoozedUntil = item.notification.snoozedUntil,
            onDismiss = { snoozeDialogItem = null },
            onConfirm = { until ->
                viewModel.snooze(item, until)
                snoozeDialogItem = null
                coroutineScope.launch { snackbarHostState.showSnackbar(snoozeSetMessage) }
            },
            onCancelSnooze = {
                val until = item.notification.snoozedUntil
                viewModel.cancelSnooze(item)
                snoozeDialogItem = null
                if (until != null) {
                    coroutineScope.showUndoSnackbar(snackbarHostState, context, snoozeRemovedMessage, undoLabel) {
                        viewModel.snooze(item, until)
                    }
                }
            },
        )
    }

    if (showExactAlarmPermissionDialog) {
        ExactAlarmPermissionDialog(
            reason = stringResource(R.string.exact_alarm_reason_snooze),
            onConfirm = {
                context.startActivity(ExactAlarmPermission.settingsIntent(context))
                showExactAlarmPermissionDialog = false
            },
            onDismiss = { showExactAlarmPermissionDialog = false },
        )
    }
}
