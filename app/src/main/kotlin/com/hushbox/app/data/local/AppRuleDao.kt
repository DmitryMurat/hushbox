package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.Flow

@Dao
interface AppRuleDao {

    @Query("SELECT * FROM app_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AppRuleEntity>>

    /**
     * Приоритет включённого правила для пары пакет+канал — `channelId = ''`, сентинел «Все каналы»
     * (см. [AppRuleEntity.ALL_CHANNELS_ID]), тоже подходит, но конкретный канал приоритетнее: `ORDER BY`
     * сортирует точное совпадение канала первым, `LIMIT 1` берёт его, если оно есть, иначе — «Все каналы».
     * `null`, если подходящего включённого правила нет вовсе.
     */
    @Query(
        """
        SELECT priority FROM app_rules
        WHERE packageName = :packageName AND enabled = 1 AND (channelId = :channelId OR channelId = '')
        ORDER BY (channelId = :channelId) DESC
        LIMIT 1
        """,
    )
    suspend fun findEnabledPriority(packageName: String, channelId: String): Priority?

    @Query("SELECT EXISTS(SELECT 1 FROM app_rules WHERE packageName = :packageName AND channelId = :channelId)")
    suspend fun exists(packageName: String, channelId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppRuleEntity)

    @Query("DELETE FROM app_rules WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun delete(packageName: String, channelId: String)

    @Query("UPDATE app_rules SET enabled = :enabled WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun setEnabled(packageName: String, channelId: String, enabled: Boolean)
}
