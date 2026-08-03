package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class NotificationContent(val title: String?, val text: String?)

@Dao
interface NotificationDao {

    @Query("SELECT id FROM notifications WHERE notificationKey = :key LIMIT 1")
    suspend fun findIdByKey(key: String): Long?

    @Query("SELECT title, text FROM notifications WHERE id = :id LIMIT 1")
    suspend fun findContentById(id: Long): NotificationContent?

    @Query("SELECT packageName FROM notifications WHERE notificationKey = :key LIMIT 1")
    suspend fun findPackageNameByKey(key: String): String?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: NotificationEntity): Long

    @Query(
        "UPDATE notifications SET title = :title, text = :text, postedAt = :postedAt, isRead = 0 " +
            "WHERE id = :id",
    )
    suspend fun updateContent(id: Long, title: String?, text: String?, postedAt: Long)

    /**
     * Вставляет новое уведомление либо обновляет существующее по [NotificationEntity.notificationKey].
     * Если заголовок и текст не изменились (приложение просто переотправило то же самое —
     * прогресс-бар, счётчик и т.п.), не трогаем `isRead`/`postedAt` — иначе такое уведомление
     * никогда не помечается прочитанным и постоянно всплывает в начало списка.
     */
    @Transaction
    suspend fun upsert(entity: NotificationEntity): Long {
        val existingId = findIdByKey(entity.notificationKey)
        if (existingId == null) {
            return insert(entity)
        }
        val existingContent = findContentById(existingId)
        if (existingContent == null || existingContent.title != entity.title || existingContent.text != entity.text) {
            updateContent(existingId, entity.title, entity.text, entity.postedAt)
        }
        return existingId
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
