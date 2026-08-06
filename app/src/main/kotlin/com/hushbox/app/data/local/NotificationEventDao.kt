package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NotificationEventDao {

    @Insert
    suspend fun insert(event: NotificationEventEntity)

    @Query("SELECT * FROM notification_events WHERE notificationId = :notificationId ORDER BY timestamp ASC")
    fun observeFor(notificationId: Long): Flow<List<NotificationEventEntity>>

    @Query("SELECT * FROM notification_events ORDER BY timestamp ASC")
    fun observeAll(): Flow<List<NotificationEventEntity>>

    @Query("DELETE FROM notification_events")
    suspend fun deleteAll()
}
