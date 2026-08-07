package com.hushbox.app.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/**
 * Скроллит [listState] наверх при смене [query] или [selectedPackage] — общая логика для
 * [NotificationListScreen] и [NotificationHistoryScreen]. Нужна отдельным эффектом (а не сразу в
 * обработчике очистки фильтра в [NotificationFilterBar]), потому что LazyColumn с key-based
 * items сам старается сохранить позицию на элементе, который был виден до смены фильтра — если
 * скроллить раньше, чем список пересчитается/подгрузится, Compose откатит скролл обратно.
 *
 * @param awaitData дожидается готовности новых данных после смены фильтра, прежде чем скроллить;
 * по умолчанию не ждёт (подходит для синхронно пересчитываемых списков), для Paging-списков
 * нужно передавать ожидание завершения рефреша.
 */
@Composable
internal fun rememberFilterScrollReset(
    listState: LazyListState,
    query: String,
    selectedPackage: String?,
    itemCount: () -> Int,
    awaitData: suspend () -> Unit = {},
) {
    LaunchedEffect(query, selectedPackage) {
        awaitData()
        if (itemCount() > 0) listState.scrollToItem(0)
    }
}
