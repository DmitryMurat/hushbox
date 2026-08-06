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

    @Transaction
    suspend fun incrementOpen(packageName: String, channelId: String, timestamp: Long) {
        val current = find(packageName, channelId)
        val opens = (current?.opens ?: 0) + 1
        val dismissals = current?.dismissals ?: 0
        upsert(
            AppAffinityEntity(
                packageName = packageName,
                channelId = channelId,
                opens = opens,
                dismissals = dismissals,
                score = opens.toDouble() / (opens + dismissals),
                updatedAt = timestamp,
            ),
        )
    }

    @Transaction
    suspend fun incrementDismiss(packageName: String, channelId: String, timestamp: Long) {
        val current = find(packageName, channelId)
        val opens = current?.opens ?: 0
        val dismissals = (current?.dismissals ?: 0) + 1
        upsert(
            AppAffinityEntity(
                packageName = packageName,
                channelId = channelId,
                opens = opens,
                dismissals = dismissals,
                score = opens.toDouble() / (opens + dismissals),
                updatedAt = timestamp,
            ),
        )
    }
}
