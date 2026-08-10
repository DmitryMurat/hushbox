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

    /** Компенсирует [incrementOpen], сделанный при ручном переносе в "важное" (см. [correctPriority]),
     *  когда пользователь отменяет эту коррекцию ([revertCorrection]). Не уходит в минус, если записи
     *  уже нет или она обнулена другим путём. */
    @Transaction
    suspend fun decrementOpen(packageName: String, channelId: String, timestamp: Long, magnitude: Double = 1.0) {
        val current = find(packageName, channelId) ?: return
        val opens = (current.opens - magnitude).coerceAtLeast(0.0)
        val dismissals = current.dismissals
        val total = opens + dismissals
        upsert(
            current.copy(
                opens = opens,
                score = if (total == 0.0) 0.5 else opens / total,
                updatedAt = timestamp,
            ),
        )
    }

    /** Компенсирует [incrementDismiss], сделанный при ручном переносе в "обычное" (см. [correctPriority]),
     *  когда пользователь отменяет эту коррекцию ([revertCorrection]). */
    @Transaction
    suspend fun decrementDismiss(packageName: String, channelId: String, timestamp: Long, magnitude: Double = 1.0) {
        val current = find(packageName, channelId) ?: return
        val dismissals = (current.dismissals - magnitude).coerceAtLeast(0.0)
        val opens = current.opens
        val total = opens + dismissals
        upsert(
            current.copy(
                dismissals = dismissals,
                score = if (total == 0.0) 0.5 else opens / total,
                updatedAt = timestamp,
            ),
        )
    }
}
