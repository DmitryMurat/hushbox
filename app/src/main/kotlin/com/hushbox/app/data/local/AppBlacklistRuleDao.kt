package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AppBlacklistRuleDao {

    @Query("SELECT * FROM app_blacklist_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AppBlacklistRuleEntity>>

    /**
     * Есть ли включённое правило чёрного списка для пары пакет+канал — `channelId = ''`, сентинел
     * «Все каналы» (см. [AppBlacklistRuleEntity.ALL_CHANNELS_ID]), тоже подходит.
     */
    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM app_blacklist_rules
            WHERE packageName = :packageName AND enabled = 1 AND (channelId = :channelId OR channelId = '')
        )
        """,
    )
    suspend fun isEnabled(packageName: String, channelId: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM app_blacklist_rules WHERE packageName = :packageName AND channelId = :channelId)")
    suspend fun exists(packageName: String, channelId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppBlacklistRuleEntity)

    @Query("DELETE FROM app_blacklist_rules WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun delete(packageName: String, channelId: String)

    @Query("UPDATE app_blacklist_rules SET enabled = :enabled WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun setEnabled(packageName: String, channelId: String, enabled: Boolean)
}
