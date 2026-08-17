package com.hushbox.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.paging.compose.LazyPagingItems

/**
 * Общий каркас экранов "постраничный список уведомлений с фильтром" — используется
 * [HistoryScreen] и [FavoritesScreen]. Пока [hasItems] не известен (null), ничего не рисует;
 * при отсутствии элементов вообще (false, независимо от фильтра — фильтровать нечего) на весь
 * экран показывает заглушку; иначе рисует строку фильтра и передаёт [content] сам список
 * (с прокруткой наверх при смене фильтра через [FilterScrollResetEffect]).
 */
@Composable
internal fun PagedNotificationListScreen(
    modifier: Modifier = Modifier,
    hasItems: Boolean?,
    pagedItems: LazyPagingItems<NotificationListItem>,
    distinctPackages: List<String>,
    query: String,
    onQueryChange: (String) -> Unit,
    selectedPackage: String?,
    onPackageSelected: (String?) -> Unit,
    emptyStateIcon: ImageVector,
    emptyStateText: String,
    content: @Composable (Modifier, LazyListState) -> Unit,
) {
    val listState = rememberLazyListState()
    FilterScrollResetEffect(
        listState = listState,
        query = query,
        selectedPackage = selectedPackage,
        itemCount = { pagedItems.itemCount },
        awaitData = { awaitPagingRefresh(pagedItems) },
    )

    when (hasItems) {
        null -> Unit
        false -> {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(text = emptyStateText, icon = emptyStateIcon)
            }
        }
        true -> {
            Column(modifier = modifier.fillMaxSize()) {
                NotificationFilterBar(
                    query = query,
                    onQueryChange = onQueryChange,
                    availableApps = distinctPackages,
                    selectedPackage = selectedPackage,
                    onPackageSelected = onPackageSelected,
                )
                content(Modifier.weight(1f), listState)
            }
        }
    }
}
