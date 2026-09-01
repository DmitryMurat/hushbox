package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ContentAffinityDao {

    @Query(
        "SELECT * FROM content_affinity WHERE packageName = :packageName AND channelId = :channelId AND templateId = :templateId",
    )
    suspend fun find(packageName: String, channelId: String, templateId: String): ContentAffinityEntity?

    @Query("SELECT * FROM content_affinity")
    fun observeAll(): Flow<List<ContentAffinityEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ContentAffinityEntity)

    @Query("DELETE FROM content_affinity")
    suspend fun deleteAll()

    @Query(
        "DELETE FROM content_affinity WHERE packageName = :packageName AND channelId = :channelId AND templateId = :templateId",
    )
    suspend fun deleteFor(packageName: String, channelId: String, templateId: String)

    /** Ретеншн (см. [com.hushbox.app.notification.NotificationRetentionRunner]) — шаблоны без событий
     *  дольше горизонта хранения. */
    @Query("DELETE FROM content_affinity WHERE updatedAt < :threshold")
    suspend fun deleteOlderThan(threshold: Long): Int

    /** Ложный промоут из двух случайно совпавших коротких текстов: одно событие и давно не обновлялись. */
    @Query("DELETE FROM content_affinity WHERE opens + dismissals <= 1.0 AND updatedAt < :threshold")
    suspend fun deleteSingletonsOlderThan(threshold: Long): Int

    @Transaction
    suspend fun incrementOpen(
        packageName: String,
        channelId: String,
        templateId: String,
        preview: String,
        timestamp: Long,
        magnitude: Double = 1.0,
    ) {
        val current = find(packageName, channelId, templateId)
        val factor = current?.let { AffinityDecay.factor(it.updatedAt, timestamp) } ?: 1.0
        val opens = (current?.opens ?: 0.0) * factor + magnitude
        val dismissals = (current?.dismissals ?: 0.0) * factor
        upsert(
            ContentAffinityEntity(
                packageName = packageName,
                channelId = channelId,
                templateId = templateId,
                preview = preview.ifEmpty { current?.preview.orEmpty() },
                opens = opens,
                dismissals = dismissals,
                score = opens / (opens + dismissals),
                updatedAt = timestamp,
            ),
        )
    }

    @Transaction
    suspend fun incrementDismiss(
        packageName: String,
        channelId: String,
        templateId: String,
        preview: String,
        timestamp: Long,
        magnitude: Double = 1.0,
    ) {
        val current = find(packageName, channelId, templateId)
        val factor = current?.let { AffinityDecay.factor(it.updatedAt, timestamp) } ?: 1.0
        val opens = (current?.opens ?: 0.0) * factor
        val dismissals = (current?.dismissals ?: 0.0) * factor + magnitude
        upsert(
            ContentAffinityEntity(
                packageName = packageName,
                channelId = channelId,
                templateId = templateId,
                preview = preview.ifEmpty { current?.preview.orEmpty() },
                opens = opens,
                dismissals = dismissals,
                score = opens / (opens + dismissals),
                updatedAt = timestamp,
            ),
        )
    }
}
