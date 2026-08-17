package com.hushbox.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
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
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.hushbox.app.R
import kotlinx.coroutines.flow.first

/**
 * Уведомления, вручную отмеченные пользователем как избранные (см. [FavoritesViewModel.favoriteItems]).
 * Меню карточки здесь урезано ([NotificationCardPagingList] с `favoritesScreen = true`) — без
 * реклассификации приоритета и без "Отложить" (снуз не нужен для уже отобранных избранных
 * уведомлений), но с пунктом «Убрать из избранного».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    viewModel: FavoritesViewModel = hiltViewModel(),
) {
    val pagedItems = viewModel.favoriteItems.collectAsLazyPagingItems()
    val distinctPackages by viewModel.availableHistoryPackages.collectAsState()
    val hasFavorites by viewModel.hasFavorites.collectAsState()
    var query by remember { mutableStateOf("") }
    var selectedPackage by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    // Скоуп заводим здесь, а не внутри NotificationCardListScaffold (её обычное поведение по
    // умолчанию) — при удалении последнего избранного hasFavorites переключает `when` ниже на ветку
    // "false" раньше, чем успевает отработать снэкбар "Отменить", и уничтожает композицию вместе с
    // её собственным rememberCoroutineScope, обрывая ещё не завершившийся showUndoSnackbar.
    val scope = rememberCoroutineScope()

    LaunchedEffect(query) { viewModel.setFavoritesQuery(query) }
    LaunchedEffect(selectedPackage) { viewModel.setFavoritesPackage(selectedPackage) }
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

    // Когда избранных нет вовсе (независимо от фильтра — фильтровать всё равно нечего), строку
    // фильтра тоже прячем и центрируем заглушку по всему экрану, а не только в области под фильтром.
    // Источник истины — прямой флоу из БД ([FavoritesViewModel.hasFavorites]), а не состояние
    // пейджинга: оно приходит быстрее и не мигает фильтром перед заглушкой. Пока ответ БД не пришёл
    // (null), фильтр/заглушку вообще не рисуем — рисовать нечего.
    when (hasFavorites) {
        null -> Unit
        false -> {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(text = stringResource(R.string.favorites_empty), icon = Icons.Filled.Star)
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
                    emptyStateIcon = Icons.Filled.Star,
                    modifier = Modifier.weight(1f),
                    listState = listState,
                    favoritesScreen = true,
                    snackbarHostState = snackbarHostState,
                    scope = scope,
                    onCardClick = { viewModel.markRead(it) },
                    onDelete = { viewModel.delete(it) },
                    onRestore = { viewModel.restore(it) },
                    onAddToFavorites = { viewModel.addToFavorites(it) },
                    onRemoveFromFavorites = { viewModel.removeFromFavorites(it) },
                )
            }
        }
    }
}
