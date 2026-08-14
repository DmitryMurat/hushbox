package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.Flow

@Dao
interface AppRuleDao {

    @Query("SELECT * FROM app_whitelist_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AppRuleEntity>>

    /**
     * Включённые правила-кандидаты для пары пакет+канал — `channelId = ''`, сентинел «Все каналы»
     * (см. [AppRuleEntity.ALL_CHANNELS_ID]), тоже подходит, но конкретный канал приоритетнее: `ORDER BY`
     * сортирует точное совпадение канала первым. Не более двух строк (по одной на канал), т.к.
     * (packageName, channelId) — первичный ключ. Финальный выбор (учёт [AppRuleEntity.textPattern])
     * делает [com.hushbox.app.data.repository.AppRuleRepositoryImpl] — сравнение подстроки с
     * заголовком/текстом уведомления не выразить чисто в SQL (регистронезависимость для кириллицы).
     */
    @Query(
        """
        SELECT * FROM app_whitelist_rules
        WHERE packageName = :packageName AND enabled = 1 AND (channelId = :channelId OR channelId = '')
        ORDER BY (channelId = :channelId) DESC
        """,
    )
    suspend fun findEnabledCandidates(packageName: String, channelId: String): List<AppRuleEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM app_whitelist_rules WHERE packageName = :packageName AND channelId = :channelId)")
    suspend fun exists(packageName: String, channelId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppRuleEntity)

    @Query("DELETE FROM app_whitelist_rules WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun delete(packageName: String, channelId: String)

    @Query("UPDATE app_whitelist_rules SET enabled = :enabled WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun setEnabled(packageName: String, channelId: String, enabled: Boolean)
}
