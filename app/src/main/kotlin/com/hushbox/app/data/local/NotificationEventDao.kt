package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Строка результата [NotificationEventDao.observeLastReasonByNotificationId]. */
data class LastReasonRow(val notificationId: Long, val reasonCode: Int?)

/** Строка результата [NotificationEventDao.observeAvgTimeToClickByPackage]. */
data class AvgTimeToClickRow(val packageName: String, val avgTimeToClickMs: Double)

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
        SELECT notificationId, reasonCode FROM notification_events e
        WHERE reasonCode IS NOT NULL
          AND timestamp = (
            SELECT MAX(timestamp) FROM notification_events e2
            WHERE e2.notificationId = e.notificationId AND e2.reasonCode IS NOT NULL
          )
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

    @Query("DELETE FROM notification_events")
    suspend fun deleteAll()
}
