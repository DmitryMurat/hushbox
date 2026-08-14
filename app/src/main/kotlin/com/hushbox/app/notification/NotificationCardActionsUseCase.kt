package com.hushbox.app.notification

import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.ui.NotificationListItem
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Действия над карточкой уведомления (прочитать, удалить, ручная коррекция приоритета,
 * избранное) — общие для всех списков (главный экран, история, избранное), которые их
 * используют. Вынесены в отдельный use case, а не продублированы в каждом из
 * [com.hushbox.app.ui.NotificationFeedViewModel]/[com.hushbox.app.ui.NotificationHistoryViewModel]/
 * [com.hushbox.app.ui.FavoritesViewModel].
 */
@Singleton
class NotificationCardActionsUseCase @Inject constructor(
    private val repository: NotificationRepository,
    private val classifierFeedback: ClassifierFeedbackUseCase,
    private val cancellationBus: NotificationCancellationBus,
) {
    /**
     * На первом прочтении LOW/IMPORTANT-уведомления внутри приложения (не через клик в шторке —
     * тот уже даёт полноценный [com.hushbox.app.data.local.NotificationEventType.OPENED]) заодно
     * применяет слабый implicit-сигнал — см. [ClassifierFeedbackUseCase.markReadWithFeedback]. Гейт
     * по `!item.notification.isRead` не даёт повторному прочтению одной и той же карточки снова
     * и снова давить на affinity.
     */
    suspend fun markRead(item: NotificationListItem) {
        val priority = item.priority
        if (!item.notification.isRead && (priority == Priority.LOW || priority == Priority.IMPORTANT)) {
            classifierFeedback.markReadWithFeedback(item.notification.id, item.notification.packageName, priority, System.currentTimeMillis())
        } else {
            repository.markRead(item.notification.id)
        }
    }

    /**
     * Как [markRead], но массово: те же новые (ещё не прочитанные) уведомления вкладки получают тот же
     * implicit-сигнал через [ClassifierFeedbackUseCase.markReadWithFeedback] — считаем, что пользователь,
     * нажимая "Пометить все как прочитанные", подтверждает выбор приложения по каждому из них, так же
     * как и при ручном клике в отдельное уведомление.
     */
    suspend fun markAllRead(items: List<NotificationListItem>, priority: Priority) {
        val timestamp = System.currentTimeMillis()
        items.forEach { item ->
            classifierFeedback.markReadWithFeedback(item.notification.id, item.notification.packageName, priority, timestamp)
        }
    }

    suspend fun delete(item: NotificationListItem) {
        repository.delete(item.notification.id)
    }

    /** Уведомление уже показано и может всё ещё висеть в шторке — коррекция в LOW должна снять его
     *  оттуда сразу же (через [NotificationCancellationBus]), а не только повлиять на будущие оповещения. */
    suspend fun correctPriority(item: NotificationListItem, priority: Priority) {
        classifierFeedback.correctPriority(item.notification.id, item.notification.packageName, priority, System.currentTimeMillis())
        if (priority == Priority.LOW) {
            cancellationBus.requestCancel(item.notification.notificationKey)
        }
    }

    suspend fun revertCorrection(item: NotificationListItem) {
        val correctedPriority = item.notification.correctedPriority ?: return
        classifierFeedback.revertCorrection(item.notification.id, item.notification.packageName, correctedPriority, System.currentTimeMillis())
    }

    suspend fun addToFavorites(item: NotificationListItem) {
        repository.setFavorite(item.notification.id, true)
    }

    suspend fun removeFromFavorites(item: NotificationListItem) {
        repository.setFavorite(item.notification.id, false)
    }
}
