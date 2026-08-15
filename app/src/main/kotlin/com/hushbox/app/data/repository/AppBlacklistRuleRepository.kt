package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.RuleKind
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Правила скрытия «пакет(+канал) → всегда скрывать» — строки [AppRuleEntity] с `kind == RuleKind.BLACKLIST`. */
interface AppBlacklistRuleRepository : AppRuleRepository {
    /**
     * Есть ли включённое правило чёрного списка для (packageName, channelId) — точным каналом либо
     * «Все каналы». Если у подходящего правила задан [AppRuleEntity.textPattern], оно
     * применяется, только когда [title]/[text] содержат эту подстроку (см. [matchesTextPattern]).
     */
    suspend fun isRuleEnabled(packageName: String?, channelId: String?, title: String? = null, text: String? = null): Boolean
}

@Singleton
class AppBlacklistRuleRepositoryImpl @Inject constructor(
    private val appRuleDao: AppRuleDao,
    private val notificationDao: NotificationDao,
    private val notificationFeatureDao: NotificationFeatureDao,
) : AppBlacklistRuleRepository {

    override fun observeRules(): Flow<List<AppRuleEntity>> = appRuleDao.observeAll(RuleKind.BLACKLIST)

    /** Гарантирует kind == BLACKLIST независимо от того, что передал вызывающий — см. комментарий у
     *  [AppWhitelistRuleRepositoryImpl.upsertRule]. */
    override suspend fun upsertRule(entity: AppRuleEntity) = appRuleDao.upsert(entity.copy(kind = RuleKind.BLACKLIST))

    override suspend fun deleteRule(id: Long) = appRuleDao.delete(id)

    override suspend fun setRuleEnabled(id: Long, enabled: Boolean) = appRuleDao.setEnabled(id, enabled)

    override suspend fun isRuleEnabled(packageName: String?, channelId: String?, title: String?, text: String?): Boolean {
        if (packageName == null) return false
        val candidates = appRuleDao.findEnabledCandidates(RuleKind.BLACKLIST, packageName, channelId ?: AppRuleEntity.ALL_CHANNELS_ID)
        return candidates.any { matchesTextPattern(it.textPattern, title, text) }
    }

    override suspend fun ruleExists(packageName: String, channelId: String, textPattern: String?, excludeId: Long): Boolean {
        val normalized = normalizeTextPattern(textPattern)
        return appRuleDao.findByAppChannel(RuleKind.BLACKLIST, packageName, channelId, excludeId)
            .any { normalizeTextPattern(it.textPattern) == normalized }
    }

    override fun observeDistinctPackagesForRules(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override suspend fun getChannelsSeenFor(packageName: String): List<String> =
        notificationFeatureDao.findDistinctChannelsForPackage(packageName)
}
