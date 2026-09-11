package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface SenderAffinityDao {

    @Query(
        "SELECT * FROM sender_affinity WHERE packageName = :packageName AND channelId = :channelId AND senderId = :senderId",
    )
    suspend fun find(packageName: String, channelId: String, senderId: String): SenderAffinityEntity?

    @Query("SELECT * FROM sender_affinity")
    fun observeAll(): Flow<List<SenderAffinityEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SenderAffinityEntity)

    @Query("DELETE FROM sender_affinity")
    suspend fun deleteAll()

    @Query(
        "DELETE FROM sender_affinity WHERE packageName = :packageName AND channelId = :channelId AND senderId = :senderId",
    )
    suspend fun deleteFor(packageName: String, channelId: String, senderId: String)

    @Query("DELETE FROM sender_affinity WHERE updatedAt < :threshold")
    suspend fun deleteOlderThan(threshold: Long): Int

    @Transaction
    suspend fun incrementOpen(
        packageName: String,
        channelId: String,
        senderId: String,
        timestamp: Long,
        magnitude: Double = 1.0,
    ) {
        val current = find(packageName, channelId, senderId)
        val factor = current?.let { AffinityDecay.factor(it.updatedAt, timestamp) } ?: 1.0
        val opens = (current?.opens ?: 0.0) * factor + magnitude
        val dismissals = (current?.dismissals ?: 0.0) * factor
        upsert(
            SenderAffinityEntity(
                packageName = packageName,
                channelId = channelId,
                senderId = senderId,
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
        senderId: String,
        timestamp: Long,
        magnitude: Double = 1.0,
    ) {
        val current = find(packageName, channelId, senderId)
        val factor = current?.let { AffinityDecay.factor(it.updatedAt, timestamp) } ?: 1.0
        val opens = (current?.opens ?: 0.0) * factor
        val dismissals = (current?.dismissals ?: 0.0) * factor + magnitude
        upsert(
            SenderAffinityEntity(
                packageName = packageName,
                channelId = channelId,
                senderId = senderId,
                opens = opens,
                dismissals = dismissals,
                score = opens / (opens + dismissals),
                updatedAt = timestamp,
            ),
        )
    }
}
