package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AvgTimeToClickRow
import com.hushbox.app.data.local.LastReasonRow
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.RuleEventCountRow
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Журнал событий по уведомлениям (POSTED/OPENED/DISMISSED/...). Обучение классификатора на
 * событии — отдельная ответственность, см. [com.hushbox.app.notification.ClassifierFeedbackUseCase]
 * и [NotificationRepository.recordEventForKey].
 */
interface NotificationEventRepository {
    suspend fun recordEvent(event: NotificationEventEntity)

    /** Последний removal-reason на уведомление — источник для отображения системной причины
     * удаления на экране отладки (см. [com.hushbox.app.data.local.NotificationEventDao.observeLastReasonByNotificationId]). */
    fun observeLastReasons(): Flow<List<LastReasonRow>>

    /** Среднее время до клика по пакету — см. [com.hushbox.app.data.local.NotificationEventDao.observeAvgTimeToClickByPackage]. */
    fun observeAvgTimeToClickByPackage(): Flow<List<AvgTimeToClickRow>>

    /** Число событий по правилам за период — см. [com.hushbox.app.data.local.NotificationEventDao.observeEventCountsByRule]. */
    fun observeEventCountsByRule(sinceTimestamp: Long): Flow<List<RuleEventCountRow>>
}

@Singleton
class NotificationEventRepositoryImpl @Inject constructor(
    private val notificationEventDao: NotificationEventDao,
) : NotificationEventRepository {

    override suspend fun recordEvent(event: NotificationEventEntity) = notificationEventDao.insert(event)

    override fun observeLastReasons(): Flow<List<LastReasonRow>> = notificationEventDao.observeLastReasonByNotificationId()

    override fun observeAvgTimeToClickByPackage(): Flow<List<AvgTimeToClickRow>> =
        notificationEventDao.observeAvgTimeToClickByPackage()

    override fun observeEventCountsByRule(sinceTimestamp: Long): Flow<List<RuleEventCountRow>> =
        notificationEventDao.observeEventCountsByRule(sinceTimestamp)
}
