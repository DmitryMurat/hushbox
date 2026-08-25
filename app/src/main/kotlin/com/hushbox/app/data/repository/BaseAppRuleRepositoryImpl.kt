package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.RuleKind
import kotlinx.coroutines.flow.Flow

/**
 * Общая реализация CRUD/поиска дубликатов/источников для [AppWhitelistRuleRepositoryImpl] и
 * [AppBlacklistRuleRepositoryImpl] — оба списка правил различаются только [kind] и специфичным
 * методом матчинга (`findEnabledRulePriority`/`isRuleEnabled`), который остаётся в наследнике.
 * Аналог [com.hushbox.app.ui.BaseRuleViewModel] на уровне репозитория.
 */
abstract class BaseAppRuleRepositoryImpl(
    protected val appRuleDao: AppRuleDao,
    private val notificationDao: NotificationDao,
    private val notificationFeatureDao: NotificationFeatureDao,
    private val kind: RuleKind,
) : AppRuleRepository {

    override fun observeRules(): Flow<List<AppRuleEntity>> = appRuleDao.observeAll(kind)

    /** Гарантирует kind == [kind] независимо от того, что передал вызывающий — чтобы через этот
     *  репозиторий нельзя было случайно записать правило не в тот список. */
    override suspend fun upsertRule(entity: AppRuleEntity) = appRuleDao.upsert(entity.copy(kind = kind))

    override suspend fun deleteRule(id: Long) = appRuleDao.delete(id)

    override suspend fun setRuleEnabled(id: Long, enabled: Boolean) = appRuleDao.setEnabled(id, enabled)

    override suspend fun replaceAllRules(entities: List<AppRuleEntity>) = appRuleDao.replaceAll(kind, entities.map { it.copy(kind = kind) })

    override suspend fun ruleExists(packageName: String, channelId: String, textPattern: String?, isNegated: Boolean, excludeId: Long): Boolean {
        val normalized = normalizeTextPattern(textPattern)
        return appRuleDao.findByAppChannel(kind, packageName, channelId, excludeId)
            .any { normalizeTextPattern(it.textPattern) == normalized && it.isNegated == isNegated }
    }

    override fun observeDistinctPackagesForRules(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override suspend fun getChannelsSeenFor(packageName: String): List<String> =
        notificationFeatureDao.findDistinctChannelsForPackage(packageName)
}
