package com.hushbox.app.data.local

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.Flow

data class NotificationContent(val title: String?, val text: String?)

/** Насколько близко по времени два поста с одинаковым содержимым, но разным notificationKey,
 * ещё считаются одним и тем же уведомлением (см. [NotificationDao.upsert]), а не совпадением
 * текста двух разных сообщений. */
private const val DUPLICATE_CONTENT_WINDOW_MS = 15_000L

@Dao
interface NotificationDao {

    /**
     * Android переиспользует один и тот же [NotificationEntity.notificationKey] для всех
     * сообщений одного чата (каждое новое сообщение — это `notify()` с тем же id/tag), поэтому
     * по ключу может существовать несколько строк — берём самую свежую (текущий "активный слот"
     * этого ключа в системной шторке).
     */
    @Query("SELECT id FROM notifications WHERE notificationKey = :key ORDER BY id DESC LIMIT 1")
    suspend fun findIdByKey(key: String): Long?

    @Query("SELECT title, text FROM notifications WHERE id = :id LIMIT 1")
    suspend fun findContentById(id: Long): NotificationContent?

    @Query("SELECT packageName FROM notifications WHERE notificationKey = :key ORDER BY id DESC LIMIT 1")
    suspend fun findPackageNameByKey(key: String): String?

    /**
     * Иногда приложение перевыпускает уведомление с новым `tag`/`id` (а значит и новым
     * [NotificationEntity.notificationKey]) просто чтобы добавить/поменять action-кнопки —
     * содержимое (заголовок/текст) при этом не меняется. [findIdByKey] такое не находит, поэтому
     * ищем недавнюю (см. [DUPLICATE_CONTENT_WINDOW_MS]) строку с тем же пакетом и содержимым.
     */
    @Query(
        """
        SELECT id FROM notifications
        WHERE packageName = :packageName AND title IS :title AND text IS :text AND postedAt >= :since
        ORDER BY id DESC LIMIT 1
        """,
    )
    suspend fun findRecentDuplicateByContent(packageName: String, title: String?, text: String?, since: Long): Long?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: NotificationEntity): Long

    @Query("UPDATE notifications SET postedAt = :postedAt WHERE id = :id")
    suspend fun updatePostedAt(id: Long, postedAt: Long)

    /**
     * Вставляет новое уведомление, либо, если по [NotificationEntity.notificationKey] уже есть
     * самая свежая строка с точно таким же заголовком/текстом, обновляет у неё только `postedAt` —
     * это повторная отправка того же самого уведомления (прогресс-бар, счётчик и т.п.), и `isRead`
     * трогать не нужно, иначе такое уведомление никогда не помечается прочитанным.
     *
     * Если же текст/заголовок отличаются — это новое сообщение в том же чате (Android даёт ему
     * тот же notificationKey, потому что приложение обновляет одно и то же системное
     * уведомление), и его нужно вставить отдельной строкой, а не затереть предыдущее: иначе
     * пользователь теряет предыдущие сообщения из истории.
     *
     * Если по notificationKey совпадения нет вовсе — прежде чем вставлять новую строку, проверяем
     * [findRecentDuplicateByContent]: то же самое уведомление могло прийти под другим key (см. его
     * комментарий) — иначе получаем в списке дубль, отличающийся только набором action-кнопок.
     */
    @Transaction
    suspend fun upsert(entity: NotificationEntity): Long {
        val existingId = findIdByKey(entity.notificationKey)
        if (existingId != null) {
            val existingContent = findContentById(existingId)
            if (existingContent != null && existingContent.title == entity.title && existingContent.text == entity.text) {
                updatePostedAt(existingId, entity.postedAt)
                return existingId
            }
        }
        val duplicateId = findRecentDuplicateByContent(
            entity.packageName,
            entity.title,
            entity.text,
            entity.postedAt - DUPLICATE_CONTENT_WINDOW_MS,
        )
        if (duplicateId != null) {
            updatePostedAt(duplicateId, entity.postedAt)
            return duplicateId
        }
        return insert(entity)
    }

    @Query("SELECT * FROM notifications ORDER BY postedAt DESC")
    fun observeAll(): Flow<List<NotificationEntity>>

    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("UPDATE notifications SET isRead = 1 WHERE id IN (:ids)")
    suspend fun markRead(ids: List<Long>)

    @Query("DELETE FROM notifications WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM notifications")
    suspend fun deleteAll()

    /**
     * Ретеншн (см. [com.hushbox.app.notification.NotificationRetentionRunner]): удаляет записи
     * старше горизонта хранения. `notification_features`/`notification_events` этих строк
     * удаляются автоматически через `ON DELETE CASCADE` (см. соответствующие Entity) — отдельных
     * запросов на них не нужно.
     */
    @Query("DELETE FROM notifications WHERE postedAt < :threshold")
    suspend fun deleteOlderThan(threshold: Long): Int

    @Query("UPDATE notifications SET correctedPriority = :priority, isRead = 1 WHERE id = :id")
    suspend fun updateCorrectedPriority(id: Long, priority: Priority)

    @Query("UPDATE notifications SET correctedPriority = NULL WHERE id = :id")
    suspend fun clearCorrectedPriority(id: Long)

    @Query("UPDATE notifications SET score = :score WHERE id = :id")
    suspend fun updateScore(id: Long, score: Double?)

    @Query("SELECT id FROM notifications WHERE notificationKey = :key ORDER BY id DESC LIMIT 1")
    fun observeIdByKey(key: String): Flow<Long?>

    /**
     * Постраничный источник для экрана «История оповещений» ([com.hushbox.app.ui.NotificationHistoryScreen]).
     * В отличие от [observeAll], фильтрует пустые уведомления и опционально — по пакету/тексту прямо
     * в SQL, не в памяти: история копится бесконечно, грузить её целиком через Flow не масштабируется.
     * Поиск по названию приложения (в отличие от старой in-memory реализации) не покрывает — оно не
     * хранится в БД, а достаётся из PackageManager; для этого есть отдельный фильтр по пакету в UI.
     */
    @Query(
        """
        SELECT * FROM notifications
        WHERE ((title IS NOT NULL AND TRIM(title) != '') OR (text IS NOT NULL AND TRIM(text) != ''))
          AND (:packageName IS NULL OR packageName = :packageName)
          AND (:query IS NULL OR title LIKE '%' || :query || '%' OR text LIKE '%' || :query || '%')
        ORDER BY postedAt DESC
        """,
    )
    fun pagingSource(packageName: String?, query: String?): PagingSource<Int, NotificationEntity>

    @Query(
        """
        SELECT DISTINCT packageName FROM notifications
        WHERE (title IS NOT NULL AND TRIM(title) != '') OR (text IS NOT NULL AND TRIM(text) != '')
        """,
    )
    fun observeDistinctPackages(): Flow<List<String>>
}
