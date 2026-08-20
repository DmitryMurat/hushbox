package com.hushbox.app.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * Скроллит [listState] наверх, когда экран открывается на вкладке [targetPriority] — сценарий
 * [NotificationsScreen] "открытие из шторки на вкладку с новыми уведомлениями"
 * ([openedPriority] == [targetPriority]). Список этой вкладки может остаться проскроленным вниз с
 * прошлого раза: HorizontalPager (beyondViewportPageCount = 1) держит соседние вкладки
 * скомпонованными между переключениями, а LazyColumn с key-based items сам не подскроллит к новым
 * элементам сверху.
 *
 * [items] дожидается первых непустых данных вкладки, прежде чем скроллить — иначе (пока список
 * ещё Loading/пуст) scrollToItem(0) будет вызван над пустым списком и ничего не даст.
 *
 * [openToken] уникален для каждого события открытия (см. MainActivity.LaunchTarget.id) и участвует
 * в ключе эффекта наравне с [openedPriority]: два открытия подряд на одну и ту же вкладку (например,
 * приложение свернули, пришло новое уведомление, снова открыли из шторки на «Скрытые») дают
 * одинаковый [openedPriority], и без openToken эффект не перезапустился бы, а список остался бы
 * проскроленным с прошлого раза.
 */
@Composable
internal fun ScrollToTopOnOpenEffect(
    listState: LazyListState,
    openedPriority: Priority?,
    targetPriority: Priority,
    items: () -> List<*>?,
    openToken: Any? = null,
) {
    LaunchedEffect(openedPriority, openToken) {
        if (openedPriority == targetPriority) {
            snapshotFlow(items).filterNotNull().first { it.isNotEmpty() }
            listState.scrollToItem(0)
        }
    }
}
