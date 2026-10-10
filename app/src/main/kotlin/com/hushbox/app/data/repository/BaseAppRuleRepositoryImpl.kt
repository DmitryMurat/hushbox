package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.notification.HideDecisionCache
import com.hushbox.app.notification.HideDecisionCacheInvalidator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * Общая реализация CRUD/поиска дубликатов/источников для [AppWhitelistRuleRepositoryImpl] и
 * [AppBlacklistRuleRepositoryImpl] — оба списка правил различаются только [kind] и специфичным
 * методом матчинга (`findEnabledRulePriority`/`isRuleEnabled`), который остаётся в наследнике, но
 * теперь построен здесь поверх общего [findMatchingRule]. Аналог [com.hushbox.app.ui.BaseRuleViewModel]
 * на уровне репозитория.
 *
 * [rulesCache] — cache-aside (лениво грузится на первое чтение) с синхронным write-through на каждую
 * запись ([upsertRule]/[deleteRule]/[setRuleEnabled]/[replaceAllRules] — единственные писатели `app_rules`
 * для этого [kind], включая восстановление бэкапа, см. [BackupRepositoryImpl]): та же suspend-функция,
 * что и сам DAO-вызов, сразу перечитывает список и кладёт в кэш — без фоновой Flow-подписки и связанной
 * с ней гонки "запись → чтение до того, как подписчик успел прогреться".
 *
 * [hideCacheInvalidator] — сброс early-hide кэша; для BLACKLIST ещё обновляет снимок прогрева
 * unconditional правил ([HideDecisionCacheInvalidator.onBlacklistRulesChanged]).
 */
abstract class BaseAppRuleRepositoryImpl(
    protected val appRuleDao: AppRuleDao,
    private val notificationDao: NotificationDao,
    private val notificationFeatureDao: NotificationFeatureDao,
    private val kind: RuleKind,
    private val hideCacheInvalidator: HideDecisionCacheInvalidator =
        HideDecisionCacheInvalidator.forTests(HideDecisionCache()),
) : AppRuleRepository {

    @Volatile private var rulesCache: List<AppRuleEntity>? = null

    override fun observeRules(): Flow<List<AppRuleEntity>> = appRuleDao.observeAll(kind)

    /** Гарантирует kind == [kind] независимо от того, что передал вызывающий — чтобы через этот
     *  репозиторий нельзя было случайно записать правило не в тот список. */
    override suspend fun upsertRule(entity: AppRuleEntity) {
        appRuleDao.upsert(entity.copy(kind = kind))
        refreshRulesCache()
    }

    override suspend fun deleteRule(id: Long) {
        appRuleDao.delete(id)
        refreshRulesCache()
    }

    override suspend fun setRuleEnabled(id: Long, enabled: Boolean) {
        appRuleDao.setEnabled(id, enabled)
        refreshRulesCache()
    }

    override suspend fun replaceAllRules(entities: List<AppRuleEntity>) {
        appRuleDao.replaceAll(kind, entities.map { it.copy(kind = kind) })
        refreshRulesCache()
    }

    private suspend fun refreshRulesCache() {
        val rules = appRuleDao.observeAll(kind).first()
        rulesCache = rules
        // Правила меняют early-hide — сбрасываем кэш; blacklist ещё прогревает peek-HIDE.
        if (kind == RuleKind.BLACKLIST) {
            hideCacheInvalidator.onBlacklistRulesChanged(rules)
        } else {
            hideCacheInvalidator.invalidateAll()
        }
    }

    private suspend fun loadedRules(): List<AppRuleEntity> =
        rulesCache ?: appRuleDao.observeAll(kind).first().also { loaded ->
            rulesCache = loaded
            if (kind == RuleKind.BLACKLIST) {
                hideCacheInvalidator.warmBlacklistSnapshot(loaded)
            }
        }

    /**
     * Общий поиск совпавшего правила для [AppWhitelistRuleRepositoryImpl]/[AppBlacklistRuleRepositoryImpl] —
     * по [rulesCache] (лениво прогревается на первое обращение), матчинг — [findMatchingRuleInMemory].
     */
    override suspend fun findMatchingRule(packageName: String?, channelId: String?, title: String?, text: String?): AppRuleEntity? =
        findMatchingRuleInMemory(loadedRules(), packageName, channelId, title, text)

    override suspend fun findUnconditionalMatchingRule(packageName: String?, channelId: String?): AppRuleEntity? =
        findUnconditionalMatchingRuleInMemory(loadedRules(), packageName, channelId)

    override suspend fun hasTextPatternRuleCandidate(packageName: String?, channelId: String?): Boolean =
        hasTextPatternRuleCandidateInMemory(loadedRules(), packageName, channelId)

    override fun peekCachedRules(): List<AppRuleEntity>? = rulesCache

    override suspend fun ensureCacheLoaded() {
        loadedRules()
    }

    override suspend fun ruleExists(packageName: String, channelId: String, textPattern: String?, isNegated: Boolean, excludeId: Long): Boolean {
        val normalized = normalizeTextPattern(textPattern)
        return appRuleDao.findByAppChannel(kind, packageName, channelId, excludeId)
            .any { normalizeTextPattern(it.textPattern) == normalized && it.isNegated == isNegated }
    }

    override fun observeDistinctPackagesForRules(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override suspend fun getChannelsSeenFor(packageName: String): List<String> =
        notificationFeatureDao.findDistinctChannelsForPackage(packageName)
}
