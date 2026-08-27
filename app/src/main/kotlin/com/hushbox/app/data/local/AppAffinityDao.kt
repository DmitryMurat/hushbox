package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AppAffinityDao {

    @Query("SELECT * FROM app_affinity WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun find(packageName: String, channelId: String): AppAffinityEntity?

    @Query("SELECT * FROM app_affinity")
    fun observeAll(): Flow<List<AppAffinityEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppAffinityEntity)

    @Query("DELETE FROM app_affinity")
    suspend fun deleteAll()

    /** Используется при откате коррекции приоритета ([com.hushbox.app.notification.ClassifierFeedbackUseCase.revertCorrection])
     *  для пары, у которой до коррекции строки affinity вообще не было — восстанавливает именно
     *  отсутствие строки, а не строку с нулевыми значениями. */
    @Query("DELETE FROM app_affinity WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun deleteFor(packageName: String, channelId: String)

    /** Ретеншн (см. [com.hushbox.app.notification.NotificationRetentionRunner]) — пары без событий
     *  дольше горизонта хранения. */
    @Query("DELETE FROM app_affinity WHERE updatedAt < :threshold")
    suspend fun deleteOlderThan(threshold: Long): Int

    /** [magnitude] — величина инкремента, по умолчанию полноценное событие (`1.0`). Используется
     *  меньшим значением для слабых implicit-сигналов (см. [com.hushbox.app.notification.ClassifierFeedbackUseCase]). */
    @Transaction
    suspend fun incrementOpen(packageName: String, channelId: String, timestamp: Long, magnitude: Double = 1.0) {
        val current = find(packageName, channelId)
        val factor = current?.let { AffinityDecay.factor(it.updatedAt, timestamp) } ?: 1.0
        val opens = (current?.opens ?: 0.0) * factor + magnitude
        val dismissals = (current?.dismissals ?: 0.0) * factor
        upsert(
            AppAffinityEntity(
                packageName = packageName,
                channelId = channelId,
                opens = opens,
                dismissals = dismissals,
                score = opens / (opens + dismissals),
                updatedAt = timestamp,
            ),
        )
    }

    @Transaction
    suspend fun incrementDismiss(packageName: String, channelId: String, timestamp: Long, magnitude: Double = 1.0) {
        val current = find(packageName, channelId)
        val factor = current?.let { AffinityDecay.factor(it.updatedAt, timestamp) } ?: 1.0
        val opens = (current?.opens ?: 0.0) * factor
        val dismissals = (current?.dismissals ?: 0.0) * factor + magnitude
        upsert(
            AppAffinityEntity(
                packageName = packageName,
                channelId = channelId,
                opens = opens,
                dismissals = dismissals,
                score = opens / (opens + dismissals),
                updatedAt = timestamp,
            ),
        )
    }
}
