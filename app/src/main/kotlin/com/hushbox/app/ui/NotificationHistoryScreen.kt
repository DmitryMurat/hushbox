package com.hushbox.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.hushbox.app.R
import kotlinx.coroutines.flow.first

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

    LaunchedEffect(query) { viewModel.setHistoryQuery(query) }
    LaunchedEffect(selectedPackage) { viewModel.setHistoryPackage(selectedPackage) }
    rememberFilterScrollReset(
        listState = listState,
        query = query,
        selectedPackage = selectedPackage,
        itemCount = { pagedItems.itemCount },
        awaitData = {
            snapshotFlow { pagedItems.loadState.refresh }.first { it is LoadState.Loading }
            snapshotFlow { pagedItems.loadState.refresh }.first { it !is LoadState.Loading }
        },
    )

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
            emptyStateText = if (query.isBlank() && selectedPackage == null) {
                stringResource(R.string.history_empty)
            } else {
                stringResource(R.string.nothing_found)
            },
            emptyStateIcon = Icons.Filled.History,
            listState = listState,
            onCardClick = { viewModel.markRead(it) },
            onReclassify = { item, priority -> viewModel.correctPriority(item, priority) },
            onRevert = { viewModel.revertCorrection(it) },
            onDelete = { viewModel.delete(it) },
            onCreateRule = onCreateRule,
            onAddToFavorites = { viewModel.addToFavorites(it) },
            onRemoveFromFavorites = { viewModel.removeFromFavorites(it) },
        )
    }
}
