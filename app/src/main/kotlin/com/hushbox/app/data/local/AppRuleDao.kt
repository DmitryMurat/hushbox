package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AppRuleDao {

    @Query("SELECT * FROM app_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AppRuleEntity>>

    /** `channelId = ''` — правило заведено на «Все каналы» этого пакета, см. [AppRuleEntity.ALL_CHANNELS_ID]. */
    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM app_rules
            WHERE packageName = :packageName AND enabled = 1 AND (channelId = :channelId OR channelId = '')
        )
        """,
    )
    suspend fun matchesEnabled(packageName: String, channelId: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM app_rules WHERE packageName = :packageName AND channelId = :channelId)")
    suspend fun exists(packageName: String, channelId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppRuleEntity)

    @Query("DELETE FROM app_rules WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun delete(packageName: String, channelId: String)

    @Query("UPDATE app_rules SET enabled = :enabled WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun setEnabled(packageName: String, channelId: String, enabled: Boolean)
}
