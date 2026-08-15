package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.Flow

@Dao
interface AppRuleDao {

    @Query("SELECT * FROM app_whitelist_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AppRuleEntity>>

    /**
     * Включённые правила-кандидаты для пары пакет+канал — `channelId = ''`, сентинел «Все каналы»
     * (см. [AppRuleEntity.ALL_CHANNELS_ID]), тоже подходит, но конкретный канал приоритетнее.
     * Внутри одного канала правило с заданным [AppRuleEntity.textPattern] приоритетнее «общего» (без
     * текста) — см. `ORDER BY`. Может быть больше одной строки на канал (в отличие от старой версии
     * с составным PK): для одного app+channel допускается несколько правил с разным textPattern.
     * Финальный выбор (сравнение подстроки с заголовком/текстом уведомления, не выразимое чисто в
     * SQL из-за регистронезависимости для кириллицы) делает
     * [com.hushbox.app.data.repository.AppRuleRepositoryImpl].
     */
    @Query(
        """
        SELECT * FROM app_whitelist_rules
        WHERE packageName = :packageName AND enabled = 1 AND (channelId = :channelId OR channelId = '')
        ORDER BY (channelId = :channelId) DESC, (textPattern IS NOT NULL) DESC
        """,
    )
    suspend fun findEnabledCandidates(packageName: String, channelId: String): List<AppRuleEntity>

    /** Правила для пары пакет+канал (для проверки дубликата по textPattern в репозитории), кроме [excludeId] — редактируемого правила. */
    @Query("SELECT * FROM app_whitelist_rules WHERE packageName = :packageName AND channelId = :channelId AND id != :excludeId")
    suspend fun findByAppChannel(packageName: String, channelId: String, excludeId: Long = 0): List<AppRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppRuleEntity)

    @Query("DELETE FROM app_whitelist_rules WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM app_whitelist_rules")
    suspend fun deleteAll()

    /** Полная замена всех правил снапшотом бэкапа — используется вместо построчного upsert, чтобы
     *  восстановление было идемпотентным (суррогатный id больше не совпадает со старыми записями). */
    @Transaction
    suspend fun replaceAll(entities: List<AppRuleEntity>) {
        deleteAll()
        entities.forEach { upsert(it.copy(id = 0)) }
    }

    @Query("UPDATE app_whitelist_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)
}
