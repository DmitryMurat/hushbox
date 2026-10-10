package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleEntity
import kotlinx.coroutines.flow.Flow

/** Общая часть [AppWhitelistRuleRepository]/[AppBlacklistRuleRepository] — оба списка правил
 *  различаются только тем, что делает совпавшее включённое правило (поднимает приоритет либо
 *  скрывает уведомление), а CRUD/поиск дубликатов/источники для формы правила одинаковы. */
interface AppRuleRepository {
    fun observeRules(): Flow<List<AppRuleEntity>>
    suspend fun upsertRule(entity: AppRuleEntity)
    suspend fun deleteRule(id: Long)
    suspend fun setRuleEnabled(id: Long, enabled: Boolean)

    /**
     * Полная замена списка этого kind целиком (а не построчный [upsertRule]) — используется
     * восстановлением из бэкапа (см. [com.hushbox.app.data.repository.BackupRepositoryImpl]):
     * у правил в снапшоте нет суррогатного id, построчный upsert с id=0 при повторном
     * восстановлении того же бэкапа плодил бы дубликаты вместо идемпотентной замены.
     */
    suspend fun replaceAllRules(entities: List<AppRuleEntity>)

    /**
     * Есть ли уже правило с такой же (packageName, channelId, textPattern, isNegated) — сравнение
     * textPattern без учёта регистра/пробелов, как и матчинг ([matchesTextPattern]); `null`/пустой
     * textPattern считается одним и тем же "пустым" условием. Правила с одинаковым текстом, но
     * разным [isNegated], дубликатами не считаются. [excludeId] — id редактируемого правила, чтобы
     * не считать его дубликатом самого себя.
     */
    suspend fun ruleExists(packageName: String, channelId: String, textPattern: String?, isNegated: Boolean = false, excludeId: Long = 0): Boolean

    /** Уникальные пакеты, уже встречавшиеся в истории оповещений — источник для выбора приложения в форме правила. */
    fun observeDistinctPackagesForRules(): Flow<List<String>>

    /** Уникальные каналы данного пакета, уже встречавшиеся в истории оповещений — источник для выбора канала в форме правила. */
    suspend fun getChannelsSeenFor(packageName: String): List<String>

    /**
     * Включённое правило, совпавшее с (packageName, channelId, title, text) — один проход
     * [findMatchingRuleInMemory]. Потребители читают с него `.priority` / `.id` / `!= null`
     * вместо повторных сканирований того же кэша (см. [com.hushbox.app.notification.PostedNotificationGate]).
     */
    suspend fun findMatchingRule(packageName: String?, channelId: String?, title: String? = null, text: String? = null): AppRuleEntity?

    /**
     * Включённое правило без textPattern на (packageName, channelId) — hide/show до extras.
     * Не использует title/text; negated-pattern сюда не попадает.
     */
    suspend fun findUnconditionalMatchingRule(packageName: String?, channelId: String?): AppRuleEntity?

    /** Есть ли включённое правило с непустым textPattern на этот пакет+канал. */
    suspend fun hasTextPatternRuleCandidate(packageName: String?, channelId: String?): Boolean

    /**
     * Снимок правил в памяти. null — кэш ещё не прогрет: вызывающий не грузит Room,
     * в том числе с главного потока слушателя.
     */
    fun peekCachedRules(): List<AppRuleEntity>?

    /** Прогрев [peekCachedRules] на фоновом старте слушателя, до первых колбэков. */
    suspend fun ensureCacheLoaded()
}
