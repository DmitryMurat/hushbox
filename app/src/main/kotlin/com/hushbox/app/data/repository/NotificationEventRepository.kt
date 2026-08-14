package com.hushbox.app.data.repository

import com.hushbox.app.data.local.LastReasonRow
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationEventEntity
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
}

@Singleton
class NotificationEventRepositoryImpl @Inject constructor(
    private val notificationEventDao: NotificationEventDao,
) : NotificationEventRepository {

    override suspend fun recordEvent(event: NotificationEventEntity) = notificationEventDao.insert(event)

    override fun observeLastReasons(): Flow<List<LastReasonRow>> = notificationEventDao.observeLastReasonByNotificationId()
}
