package com.hushbox.app.notification

import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.di.SnoozeAlarmScheduler
import com.hushbox.app.ui.NotificationListItem
import com.hushbox.app.widget.WidgetUpdater
import javax.inject.Inject
import javax.inject.Singleton

/** Снимок удалённого уведомления вместе с его признаками классификатора ([NotificationFeatureEntity],
 *  каскадно стирается вместе с уведомлением) — достаточно, чтобы [NotificationCardActionsUseCase.restore]
 *  вернул ровно исходное состояние, а не только видимую в списке карточку. [features] — `null`, если
 *  строки признаков не было и на момент удаления (например, совсем старая запись до Фазы 2-3). */
data class DeletedNotificationSnapshot(
    val notification: NotificationEntity,
    val features: NotificationFeatureEntity?,
)

/** Снимок ручной коррекции приоритета ([NotificationCardActionsUseCase.correctPriority]) —
 *  [notification] хранит состояние карточки (в первую очередь `correctedPriority`/`scoreAfter`)
 *  непосредственно до коррекции, [classifierSnapshot] — состояние весов/affinity связки
 *  пакет+канал до неё (см. [ClassifierAdjustmentSnapshot]). Вместе достаточно, чтобы
 *  [NotificationCardActionsUseCase.revertCorrection] восстановил ровно исходное состояние. */
data class PriorityCorrectionSnapshot(
    val notification: NotificationEntity,
    val classifierSnapshot: ClassifierAdjustmentSnapshot?,
)

/**
 * Действия над карточкой уведомления (прочитать, удалить, ручная коррекция приоритета,
 * избранное) — общие для всех списков (главный экран, история, избранное), которые их
 * используют. Вынесены в отдельный use case, а не продублированы в каждом из
 * [com.hushbox.app.ui.NotificationFeedViewModel]/[com.hushbox.app.ui.HistoryViewModel]/
 * [com.hushbox.app.ui.FavoritesViewModel].
 */
@Singleton
class NotificationCardActionsUseCase @Inject constructor(
    private val repository: NotificationRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val classifierFeedback: ClassifierFeedbackUseCase,
    private val cancellationBus: NotificationCancellationBus,
    private val snoozeAlarmScheduler: SnoozeAlarmScheduler,
    private val widgetUpdater: WidgetUpdater,
    private val statusNotifierRefresher: StatusNotifierRefresher,
) {
    /**
     * На первом прочтении LOW/IMPORTANT-уведомления внутри приложения (не через клик в шторке —
     * тот уже даёт полноценный [com.hushbox.app.data.local.NotificationEventType.OPENED]) заодно
     * применяет слабый implicit-сигнал — см. [ClassifierFeedbackUseCase.markReadWithFeedback]. Гейт
     * по `!item.notification.isRead` не даёт повторному прочтению одной и той же карточки снова
     * и снова давить на affinity.
     *
     * Для «Скрытых» (LOW) сразу пересобирает сводку шторки и виджетов через
     * [StatusNotifierRefresher.refresh] — иначе точка непрочитанного ждала бы задебаунсенную
     * Room-подписку в [HushboxStatusNotifier.start]. Для остальных приоритетов достаточно явной
     * перерисовки виджетов.
     */
    suspend fun markRead(item: NotificationListItem) {
        val priority = item.priority
        if (!item.notification.isRead && (priority == Priority.LOW || priority == Priority.IMPORTANT)) {
            classifierFeedback.markReadWithFeedback(item.notification.id, item.notification.packageName, priority, System.currentTimeMillis())
        } else {
            repository.markRead(item.notification.id)
        }
        refreshStatusSurfaceAfterRead(priority)
    }

    /**
     * Как [markRead], но массово: те же новые (ещё не прочитанные) уведомления вкладки получают тот же
     * implicit-сигнал через [ClassifierFeedbackUseCase.markReadWithFeedback] — считаем, что пользователь,
     * нажимая "Пометить все как прочитанные", подтверждает выбор приложения по каждому из них, так же
     * как и при ручном клике в отдельное уведомление.
     *
     * Для вкладки «Скрытые» (LOW) сразу пересобирает сводку шторки и виджетов через
     * [StatusNotifierRefresher.refresh] — иначе точка непрочитанного в заголовке статус-уведомления
     * и на виджете ждала бы задебаунсенную Room-подписку в [HushboxStatusNotifier.start]. Для
     * остальных вкладок достаточно явной перерисовки виджетов — см. комментарий в [markRead].
     */
    suspend fun markAllRead(items: List<NotificationListItem>, priority: Priority) {
        val timestamp = System.currentTimeMillis()
        items.forEach { item ->
            classifierFeedback.markReadWithFeedback(item.notification.id, item.notification.packageName, priority, timestamp)
        }
        refreshStatusSurfaceAfterRead(priority)
    }

    private suspend fun refreshStatusSurfaceAfterRead(priority: Priority) {
        if (priority == Priority.LOW) {
            statusNotifierRefresher.refresh()
        } else {
            widgetUpdater.updateAll()
        }
    }

    /** Захватывает признаки классификатора ДО удаления — они каскадно стираются вместе со строкой
     *  уведомления, и без снимка "Отменить" не смог бы вернуть их обратно (см. [restore]). */
    suspend fun delete(item: NotificationListItem): DeletedNotificationSnapshot {
        val features = classifierDataRepository.getFeatures(item.notification.id)
        repository.delete(item.notification.id)
        return DeletedNotificationSnapshot(item.notification, features)
    }

    /** Отмена ("Undo") удаления — восстанавливает и саму запись, и её признаки классификатора
     *  (если были), т.е. ровно исходное состояние, а не только видимую в списке карточку. */
    suspend fun restore(snapshot: DeletedNotificationSnapshot) {
        repository.restore(snapshot.notification)
        snapshot.features?.let { classifierDataRepository.saveFeatures(it) }
    }

    /** Уведомление уже показано и может всё ещё висеть в шторке — коррекция в LOW должна снять его
     *  оттуда сразу же (через [NotificationCancellationBus]), а не только повлиять на будущие оповещения.
     *  Возвращает снимок состояния до коррекции ([PriorityCorrectionSnapshot]) — без него
     *  [revertCorrection] не смог бы восстановить его точно (см. [ClassifierFeedbackUseCase.correctPriority]). */
    suspend fun correctPriority(item: NotificationListItem, priority: Priority): PriorityCorrectionSnapshot {
        val classifierSnapshot = classifierFeedback.correctPriority(item.notification.id, item.notification.packageName, priority, System.currentTimeMillis())
        when (priority) {
            // LOW: снять из шторки. Для ongoing-статуса listener усыпляет, cancel его не берёт.
            Priority.LOW -> cancellationBus.requestCancel(item.notification.notificationKey)
            Priority.IMPORTANT -> {
                if (item.notification.ratingSnoozed) {
                    repository.setRatingSnoozed(item.notification.id, false)
                }
                // Усыплённый рейтинг и ongoing-статус возвращаются в шторку одним и тем же 1 мс.
                cancellationBus.requestUnsnooze(item.notification.notificationKey)
            }
            else -> Unit
        }
        return PriorityCorrectionSnapshot(item.notification, classifierSnapshot)
    }

    /** Отмена ("Undo") ручной коррекции — восстанавливает и приоритет уведомления, и веса/affinity
     *  связки пакет+канал точно к состоянию из [snapshot], а не компенсирующим шагом SGD в обратную
     *  сторону (см. [ClassifierFeedbackUseCase.revertCorrection]). */
    suspend fun revertCorrection(snapshot: PriorityCorrectionSnapshot) {
        classifierFeedback.revertCorrection(
            snapshot.notification.id,
            snapshot.notification.correctedPriority,
            snapshot.notification.scoreAfter,
            snapshot.classifierSnapshot,
            System.currentTimeMillis(),
        )
        if (snapshot.notification.ratingSnoozed) {
            repository.setRatingSnoozed(snapshot.notification.id, true)
            cancellationBus.requestRatingSnooze(snapshot.notification.notificationKey)
            return
        }
        // Отмена «в важные» снова прячет ongoing-статус; отмена «в скрытые» возвращает его в шторку.
        when (snapshot.notification.correctedPriority ?: snapshot.notification.classifiedPriority) {
            Priority.LOW -> cancellationBus.requestCancel(snapshot.notification.notificationKey)
            Priority.IMPORTANT -> cancellationBus.requestUnsnooze(snapshot.notification.notificationKey)
            else -> Unit
        }
    }

    suspend fun addToFavorites(item: NotificationListItem) {
        repository.setFavorite(item.notification.id, true)
    }

    suspend fun removeFromFavorites(item: NotificationListItem) {
        repository.setFavorite(item.notification.id, false)
    }

    /** Откладывает уведомление до [until] (epoch millis) — ставит точный будильник через
     *  [SnoozeAlarmScheduler] (см. [SnoozeAlarmReceiver]). Уведомление ещё может висеть в шторке
     *  (снуз не обязательно означает, что оно уже прочитано/скрыто) — снимаем его оттуда сразу же,
     *  как и при коррекции в LOW (см. [correctPriority]), иначе пользователь увидит один и тот же
     *  алерт и в шторке, и позже снова от [SnoozeAlarmReceiver]. */
    suspend fun snooze(item: NotificationListItem, until: Long) {
        repository.setSnoozedUntil(item.notification.id, until)
        snoozeAlarmScheduler.schedule(item.notification.id, until)
        cancellationBus.requestCancel(item.notification.notificationKey)
    }

    /** Снимает отложенность досрочно, не дожидаясь [SnoozeAlarmReceiver] — отменяет и сам будильник. */
    suspend fun cancelSnooze(item: NotificationListItem) {
        repository.setSnoozedUntil(item.notification.id, null)
        snoozeAlarmScheduler.cancel(item.notification.id)
    }
}
