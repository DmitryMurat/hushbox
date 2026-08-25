package com.hushbox.app.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * Скроллит [listState] наверх, когда вкладка становится текущей ([isCurrentPage]), если среди
 * элементов [items] выше текущего фокуса (индекс < listState.firstVisibleItemIndex, т.е. более
 * поздние по времени — список отсортирован по убыванию postedAt) есть хотя бы один непрочитанный
 * (см. [isUnread]). Список мог остаться проскролленным вниз с прошлого раза (HorizontalPager с
 * beyondViewportPageCount = 1 держит вкладки скомпонованными между переключениями, а LazyColumn с
 * key-based items сам не подскроллит к новым элементам сверху).
 *
 * Никогда не скроллит вниз: если непрочитанных выше фокуса нет (включая случай, когда фокус уже
 * наверху), позиция списка не трогается.
 */
@Composable
internal fun <T> ScrollUpToUnreadAboveFocusEffect(
    listState: LazyListState,
    isCurrentPage: Boolean,
    items: () -> List<T>?,
    isUnread: (T) -> Boolean,
) {
    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage) return@LaunchedEffect
        val currentItems = snapshotFlow(items).filterNotNull().first { it.isNotEmpty() }
        val focusIndex = listState.firstVisibleItemIndex
        val hasUnreadAboveFocus = currentItems.take(focusIndex).any(isUnread)
        if (hasUnreadAboveFocus) {
            listState.scrollToItem(0)
        }
    }
}
