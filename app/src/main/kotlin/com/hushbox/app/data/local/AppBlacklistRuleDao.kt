package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AppBlacklistRuleDao {

    @Query("SELECT * FROM app_blacklist_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AppBlacklistRuleEntity>>

    /**
     * Включённые правила-кандидаты для пары пакет+канал — `channelId = ''`, сентинел «Все каналы»
     * (см. [AppBlacklistRuleEntity.ALL_CHANNELS_ID]), тоже подходит, конкретный канал приоритетнее,
     * а внутри канала правило с заданным textPattern приоритетнее «общего». Финальный выбор (учёт
     * [AppBlacklistRuleEntity.textPattern]) делает
     * [com.hushbox.app.data.repository.AppBlacklistRuleRepositoryImpl] — см. комментарий к
     * [AppRuleDao.findEnabledCandidates].
     */
    @Query(
        """
        SELECT * FROM app_blacklist_rules
        WHERE packageName = :packageName AND enabled = 1 AND (channelId = :channelId OR channelId = '')
        ORDER BY (channelId = :channelId) DESC, (textPattern IS NOT NULL) DESC
        """,
    )
    suspend fun findEnabledCandidates(packageName: String, channelId: String): List<AppBlacklistRuleEntity>

    /** Правила для пары пакет+канал (для проверки дубликата по textPattern в репозитории), кроме [excludeId] — редактируемого правила. */
    @Query("SELECT * FROM app_blacklist_rules WHERE packageName = :packageName AND channelId = :channelId AND id != :excludeId")
    suspend fun findByAppChannel(packageName: String, channelId: String, excludeId: Long = 0): List<AppBlacklistRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppBlacklistRuleEntity)

    @Query("DELETE FROM app_blacklist_rules WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM app_blacklist_rules")
    suspend fun deleteAll()

    /** Полная замена всех правил снапшотом бэкапа — см. [AppRuleDao.replaceAll]. */
    @Transaction
    suspend fun replaceAll(entities: List<AppBlacklistRuleEntity>) {
        deleteAll()
        entities.forEach { upsert(it.copy(id = 0)) }
    }

    @Query("UPDATE app_blacklist_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)
}
