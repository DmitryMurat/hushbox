package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Строка результата [NotificationEventDao.observeLastReasonByNotificationId]. */
data class LastReasonRow(val notificationId: Long, val reasonCode: Int?)

/** Строка результата [NotificationEventDao.observeAvgTimeToClickByPackage]. */
data class AvgTimeToClickRow(val packageName: String, val avgTimeToClickMs: Double)

/** Строка результата [NotificationEventDao.observeEventCountsByRule] — число событий одного типа
 *  ([eventType]), залогированных при срабатывании правила [ruleId], за выбранный период. */
data class RuleEventCountRow(val ruleId: Long, val eventType: NotificationEventType, val count: Int)

@Dao
interface NotificationEventDao {

    @Insert
    suspend fun insert(event: NotificationEventEntity)

    @Query("SELECT * FROM notification_events WHERE notificationId = :notificationId ORDER BY timestamp ASC")
    fun observeFor(notificationId: Long): Flow<List<NotificationEventEntity>>

    /**
     * Последний removal-reason на уведомление (см. [com.hushbox.app.notification.NotificationEnricher] —
     * используется для отображения системной причины удаления на экране отладки). Раньше это
     * считалось в Kotlin группировкой всей истории событий ([observeFor]-подобного полного списка) —
     * с ростом истории (append-only лог) становилось всё дороже; здесь это одна SQL-агрегация,
     * возвращающая ровно по одной строке на уведомление с ненулевым reasonCode.
     */
    @Query(
        """
        SELECT e.notificationId AS notificationId, e.reasonCode AS reasonCode
        FROM notification_events e
        INNER JOIN (
            SELECT notificationId, MAX(timestamp) AS maxTimestamp
            FROM notification_events
            WHERE reasonCode IS NOT NULL
            GROUP BY notificationId
        ) latest ON e.notificationId = latest.notificationId AND e.timestamp = latest.maxTimestamp
        WHERE e.reasonCode IS NOT NULL
        """,
    )
    fun observeLastReasonByNotificationId(): Flow<List<LastReasonRow>>

    /**
     * Среднее время от показа до открытия уведомления, в миллисекундах, по каждому пакету —
     * компонент "среднее время до клика" в рейтинге полезности приложений на экране «Статистика»
     * (см. [com.hushbox.app.notification.aggregateAppUsefulness]). Считается SQL-агрегацией
     * (join с `notifications` за `postedAt`), а не в Kotlin по всей истории событий — та же
     * причина, что и у [observeLastReasonByNotificationId].
     */
    @Query(
        """
        SELECT n.packageName AS packageName, AVG(e.timestamp - n.postedAt) AS avgTimeToClickMs
        FROM notification_events e
        JOIN notifications n ON n.id = e.notificationId
        WHERE e.eventType = 'OPENED'
        GROUP BY n.packageName
        """,
    )
    fun observeAvgTimeToClickByPackage(): Flow<List<AvgTimeToClickRow>>

    /**
     * Число событий по типам для каждого сработавшего правила с [timestamp] не раньше
     * [sinceTimestamp] — источник для дашборда «Эффективность правил» на экране «Статистика»
     * (см. [com.hushbox.app.notification.aggregateRuleEffectiveness]).
     */
    @Query(
        """
        SELECT ruleId, eventType, COUNT(*) AS count
        FROM notification_events
        WHERE ruleId IS NOT NULL AND timestamp >= :sinceTimestamp
        GROUP BY ruleId, eventType
        """,
    )
    fun observeEventCountsByRule(sinceTimestamp: Long): Flow<List<RuleEventCountRow>>

    /** Обучающие и коррекционные события по списку уведомлений — для сидирования шаблонной affinity. */
    @Query(
        """
        SELECT * FROM notification_events
        WHERE notificationId IN (:notificationIds)
          AND eventType IN (
            'OPENED', 'DISMISSED', 'MARKED_IMPORTANT', 'MARKED_NORMAL',
            'READ_IMPORTANT', 'READ_HIDDEN'
          )
        ORDER BY timestamp ASC
        """,
    )
    suspend fun findTrainingEventsFor(notificationIds: List<Long>): List<NotificationEventEntity>

    @Query("DELETE FROM notification_events")
    suspend fun deleteAll()
}
