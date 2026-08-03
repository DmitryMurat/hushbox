package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface NotificationDao {

    @Query("SELECT id FROM notifications WHERE notificationKey = :key LIMIT 1")
    suspend fun findIdByKey(key: String): Long?

    @Query("SELECT packageName FROM notifications WHERE notificationKey = :key LIMIT 1")
    suspend fun findPackageNameByKey(key: String): String?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: NotificationEntity): Long

    @Query(
        "UPDATE notifications SET title = :title, text = :text, postedAt = :postedAt, isRead = 0 " +
            "WHERE id = :id",
    )
    suspend fun updateContent(id: Long, title: String?, text: String?, postedAt: Long)

    /** Вставляет новое уведомление либо обновляет существующее по [NotificationEntity.notificationKey]. */
    @Transaction
    suspend fun upsert(entity: NotificationEntity): Long {
        val existingId = findIdByKey(entity.notificationKey)
        return if (existingId != null) {
            updateContent(existingId, entity.title, entity.text, entity.postedAt)
            existingId
        } else {
            insert(entity)
        }
    }

    @Query("SELECT * FROM notifications ORDER BY postedAt DESC")
    fun observeAll(): Flow<List<NotificationEntity>>

    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("SELECT id FROM notifications WHERE notificationKey = :key LIMIT 1")
    fun observeIdByKey(key: String): Flow<Long?>

    @Query("DELETE FROM notifications")
    suspend fun deleteAll()
}
