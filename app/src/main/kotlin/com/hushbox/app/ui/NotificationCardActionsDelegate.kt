package com.hushbox.app.ui

import com.hushbox.app.notification.DeletedNotificationSnapshot
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.PriorityCorrectionSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Обёртка над [NotificationCardActionsUseCase] для ViewModel списков уведомлений
 * ([HistoryViewModel]/[FavoritesViewModel]/[NotificationFeedViewModel]) — оборачивает каждый вызов
 * в [scope] (обычно `viewModelScope`), кроме `delete`/`restore`/`correctPriority`/`revertCorrection`
 * (см. их докстринги в [NotificationCardActionsUseCase] — снимок для снэкбара "Отменить" нужен
 * вызывающей стороне синхронно, не в фоне). Каждая ViewModel сама решает, какое подмножество
 * методов пробросить наружу как свой публичный API.
 */
class NotificationCardActionsDelegate(
    private val scope: CoroutineScope,
    private val cardActions: NotificationCardActionsUseCase,
) {
    fun markRead(item: NotificationListItem) {
        scope.launch { cardActions.markRead(item) }
    }

    suspend fun delete(item: NotificationListItem): DeletedNotificationSnapshot = cardActions.delete(item)

    suspend fun restore(snapshot: DeletedNotificationSnapshot) = cardActions.restore(snapshot)

    suspend fun correctPriority(item: NotificationListItem, priority: Priority): PriorityCorrectionSnapshot =
        cardActions.correctPriority(item, priority)

    suspend fun revertCorrection(snapshot: PriorityCorrectionSnapshot) = cardActions.revertCorrection(snapshot)

    fun addToFavorites(item: NotificationListItem) {
        scope.launch { cardActions.addToFavorites(item) }
    }

    fun removeFromFavorites(item: NotificationListItem) {
        scope.launch { cardActions.removeFromFavorites(item) }
    }

    fun snooze(item: NotificationListItem, until: Long) {
        scope.launch { cardActions.snooze(item, until) }
    }

    fun cancelSnooze(item: NotificationListItem) {
        scope.launch { cardActions.cancelSnooze(item) }
    }

    /** Suspend-варианты для undo-снэкбара — откат должен завершиться до выхода из [runUndoSnackbar]. */
    suspend fun snoozeAwait(item: NotificationListItem, until: Long) = cardActions.snooze(item, until)

    suspend fun cancelSnoozeAwait(item: NotificationListItem) = cardActions.cancelSnooze(item)
}
