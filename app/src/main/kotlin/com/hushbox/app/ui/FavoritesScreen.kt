package com.hushbox.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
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
 * Уведомления, вручную отмеченные пользователем как избранные (см. [NotificationFeedViewModel.favoriteItems]).
 * Меню карточки здесь урезано ([NotificationCardPagingList] с `favoritesScreen = true`) — без
 * реклассификации приоритета и без «Создать правило», но с пунктом «Убрать из избранного».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    modifier: Modifier = Modifier,
    viewModel: NotificationFeedViewModel = hiltViewModel(),
    onCreateRule: (NotificationListItem) -> Unit = {},
) {
    val pagedItems = viewModel.favoriteItems.collectAsLazyPagingItems()
    val distinctPackages by viewModel.availableHistoryPackages.collectAsState()
    var query by remember { mutableStateOf("") }
    var selectedPackage by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(query) { viewModel.setFavoritesQuery(query) }
    LaunchedEffect(selectedPackage) { viewModel.setFavoritesPackage(selectedPackage) }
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
                stringResource(R.string.favorites_empty)
            } else {
                stringResource(R.string.nothing_found)
            },
            emptyStateIcon = Icons.Filled.Star,
            listState = listState,
            favoritesScreen = true,
            onCardClick = { viewModel.markRead(it) },
            onDelete = { viewModel.delete(it) },
            onCreateRule = onCreateRule,
            onRemoveFromFavorites = { viewModel.removeFromFavorites(it) },
        )
    }
}
