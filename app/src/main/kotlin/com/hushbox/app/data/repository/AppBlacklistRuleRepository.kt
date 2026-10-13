package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.notification.HideDecisionCache
import com.hushbox.app.notification.HideDecisionCacheInvalidator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Пустой чёрный список для ручной сборки [com.hushbox.app.notification.NotificationEnricher]
 * в тестах, которые не передают репозиторий. Hilt в приложении подставляет
 * [AppBlacklistRuleRepositoryImpl] и этот объект не использует.
 */
internal class EmptyAppBlacklistRuleRepository : AppBlacklistRuleRepository {
    override fun observeRules(): Flow<List<AppRuleEntity>> = flowOf(emptyList())
    override suspend fun upsertRule(entity: AppRuleEntity) = Unit
    override suspend fun deleteRule(id: Long) = Unit
    override suspend fun setRuleEnabled(id: Long, enabled: Boolean) = Unit
    override suspend fun replaceAllRules(entities: List<AppRuleEntity>) = Unit
    override suspend fun ruleExists(
        packageName: String,
        channelId: String,
        textPattern: String?,
        isNegated: Boolean,
        excludeId: Long,
    ): Boolean = false
    override fun observeDistinctPackagesForRules(): Flow<List<String>> = flowOf(emptyList())
    override suspend fun getChannelsSeenFor(packageName: String): List<String> = emptyList()
    override suspend fun findMatchingRule(
        packageName: String?,
        channelId: String?,
        title: String?,
        text: String?,
    ): AppRuleEntity? = null
    override suspend fun findUnconditionalMatchingRule(packageName: String?, channelId: String?): AppRuleEntity? = null
    override suspend fun hasTextPatternRuleCandidate(packageName: String?, channelId: String?): Boolean = false
    override fun peekCachedRules(): List<AppRuleEntity>? = emptyList()
    override suspend fun ensureCacheLoaded() = Unit
    override suspend fun isRuleEnabled(packageName: String?, channelId: String?, title: String?, text: String?): Boolean = false
    override suspend fun findEnabledRuleId(packageName: String?, channelId: String?, title: String?, text: String?): Long? = null
}

/** Правила скрытия «пакет(+канал) → всегда скрывать» — строки [AppRuleEntity] с `kind == RuleKind.BLACKLIST`. */
interface AppBlacklistRuleRepository : AppRuleRepository {
    /**
     * Есть ли включённое правило чёрного списка для (packageName, channelId) — точным каналом либо
     * «Все каналы». Если у подходящего правила задан [AppRuleEntity.textPattern], оно
     * применяется, только когда [title]/[text] содержат эту подстроку (см. [matchesTextPattern]).
     */
    suspend fun isRuleEnabled(packageName: String?, channelId: String?, title: String? = null, text: String? = null): Boolean

    /**
     * То же совпадение, что и [isRuleEnabled], но возвращает [AppRuleEntity.id] сработавшего
     * правила вместо булева результата — для логирования в [com.hushbox.app.data.local.NotificationEventEntity.ruleId]
     * (дашборд «Эффективность правил»). `null`, если подходящего правила нет.
     */
    suspend fun findEnabledRuleId(packageName: String?, channelId: String?, title: String? = null, text: String? = null): Long?
}

@Singleton
class AppBlacklistRuleRepositoryImpl @Inject constructor(
    appRuleDao: AppRuleDao,
    notificationDao: NotificationDao,
    notificationFeatureDao: NotificationFeatureDao,
    hideCacheInvalidator: HideDecisionCacheInvalidator =
        HideDecisionCacheInvalidator.forTests(HideDecisionCache()),
) : BaseAppRuleRepositoryImpl(appRuleDao, notificationDao, notificationFeatureDao, RuleKind.BLACKLIST, hideCacheInvalidator),
    AppBlacklistRuleRepository {

    override suspend fun isRuleEnabled(packageName: String?, channelId: String?, title: String?, text: String?): Boolean =
        findMatchingRule(packageName, channelId, title, text) != null

    override suspend fun findEnabledRuleId(packageName: String?, channelId: String?, title: String?, text: String?): Long? =
        findMatchingRule(packageName, channelId, title, text)?.id
}
