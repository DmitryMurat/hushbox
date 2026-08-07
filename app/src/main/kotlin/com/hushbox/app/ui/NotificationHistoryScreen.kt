package com.hushbox.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.paging.compose.collectAsLazyPagingItems
import com.hushbox.app.R

/**
 * Полный список уведомлений (все приоритеты, включая прочитанные) с фильтром по приложению
 * и поиском по тексту — в отличие от вкладок MainScreen, не ограничен одним приоритетом.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationHistoryScreen(
    modifier: Modifier = Modifier,
    viewModel: NotificationFeedViewModel = hiltViewModel(),
    onCreateRule: (NotificationListItem) -> Unit = {},
) {
    val pagedItems = viewModel.historyItems.collectAsLazyPagingItems()
    val distinctPackages by viewModel.availableHistoryPackages.collectAsState()
    var query by remember { mutableStateOf("") }
    var selectedPackage by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    // Список приложений для фильтра — все пакеты, когда-либо попавшие в историю (из БД, не из
    // текущей страницы), отсортированные по названию; лейблы могут ещё не быть в кэше при первом
    // отображении, тогда сортируются по packageName до подгрузки.
    val availableApps = remember(distinctPackages) {
        distinctPackages.sortedBy { AppIconCache.peekLabel(it) ?: it }
    }

    LaunchedEffect(query) { viewModel.setHistoryQuery(query) }
    LaunchedEffect(selectedPackage) { viewModel.setHistoryPackage(selectedPackage) }

    Column(modifier = modifier.fillMaxSize()) {
        NotificationFilterBar(
            query = query,
            onQueryChange = { query = it },
            availableApps = availableApps,
            selectedPackage = selectedPackage,
            onPackageSelected = { selectedPackage = it },
            listState = listState,
        )

        NotificationCardPagingList(
            items = pagedItems,
            emptyStateText = if (query.isBlank() && selectedPackage == null) {
                stringResource(R.string.history_empty)
            } else {
                stringResource(R.string.nothing_found)
            },
            listState = listState,
            onCardClick = { viewModel.markRead(it) },
            onReclassify = { item, priority -> viewModel.correctPriority(item, priority) },
            onRevert = { viewModel.revertCorrection(it) },
            onDelete = { viewModel.delete(it) },
            onCreateRule = onCreateRule,
        )
    }
}
