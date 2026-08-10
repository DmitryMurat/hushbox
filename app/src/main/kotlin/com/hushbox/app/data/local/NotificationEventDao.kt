package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Строка результата [NotificationEventDao.observeLastReasonByNotificationId]. */
data class LastReasonRow(val notificationId: Long, val reasonCode: Int?)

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

    @Query("DELETE FROM notification_events")
    suspend fun deleteAll()
}
