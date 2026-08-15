package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** DAO единой таблицы `app_rules` — [RuleKind] различает белый/чёрный список, поэтому каждый метод,
 *  который раньше был жёстко привязан к одной из двух отдельных таблиц, теперь принимает [RuleKind]
 *  первым параметром. */
@Dao
interface AppRuleDao {

    @Query("SELECT * FROM app_rules WHERE kind = :kind ORDER BY createdAt DESC")
    fun observeAll(kind: RuleKind): Flow<List<AppRuleEntity>>

    /**
     * Включённые правила-кандидаты для (kind, пакет, канал) — `channelId = ''`, сентинел «Все
     * каналы» (см. [AppRuleEntity.ALL_CHANNELS_ID]), тоже подходит, но конкретный канал приоритетнее.
     * Внутри одного канала правило с заданным [AppRuleEntity.textPattern] приоритетнее «общего» (без
     * текста) — см. `ORDER BY`. Может быть больше одной строки на канал (суррогатный PK, а не
     * составной): для одного kind+app+channel допускается несколько правил с разным textPattern.
     * Финальный выбор (сравнение подстроки с заголовком/текстом уведомления, не выразимое чисто в
     * SQL из-за регистронезависимости для кириллицы) делает
     * [com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl]/
     * [com.hushbox.app.data.repository.AppBlacklistRuleRepositoryImpl].
     */
    @Query(
        """
        SELECT * FROM app_rules
        WHERE kind = :kind AND packageName = :packageName AND enabled = 1 AND (channelId = :channelId OR channelId = '')
        ORDER BY (channelId = :channelId) DESC, (textPattern IS NOT NULL) DESC
        """,
    )
    suspend fun findEnabledCandidates(kind: RuleKind, packageName: String, channelId: String): List<AppRuleEntity>

    /** Правила для (kind, пакет, канал) (для проверки дубликата по textPattern в репозитории), кроме [excludeId] — редактируемого правила. */
    @Query("SELECT * FROM app_rules WHERE kind = :kind AND packageName = :packageName AND channelId = :channelId AND id != :excludeId")
    suspend fun findByAppChannel(kind: RuleKind, packageName: String, channelId: String, excludeId: Long = 0): List<AppRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppRuleEntity)

    @Query("DELETE FROM app_rules WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM app_rules WHERE kind = :kind")
    suspend fun deleteAll(kind: RuleKind)

    /** Полная замена правил данного [kind] снапшотом бэкапа — используется вместо построчного
     *  upsert, чтобы восстановление было идемпотентным (суррогатный id больше не совпадает со
     *  старыми записями), и не задевает правила другого kind. */
    @Transaction
    suspend fun replaceAll(kind: RuleKind, entities: List<AppRuleEntity>) {
        deleteAll(kind)
        entities.forEach { upsert(it.copy(id = 0, kind = kind)) }
    }

    @Query("UPDATE app_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)
}
