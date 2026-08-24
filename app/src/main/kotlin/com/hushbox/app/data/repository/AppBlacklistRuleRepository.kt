package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.RuleKind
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
) : BaseAppRuleRepositoryImpl(appRuleDao, notificationDao, notificationFeatureDao, RuleKind.BLACKLIST),
    AppBlacklistRuleRepository {

    override suspend fun isRuleEnabled(packageName: String?, channelId: String?, title: String?, text: String?): Boolean =
        findMatchingRule(packageName, channelId, title, text) != null

    override suspend fun findEnabledRuleId(packageName: String?, channelId: String?, title: String?, text: String?): Long? =
        findMatchingRule(packageName, channelId, title, text)?.id

    private suspend fun findMatchingRule(packageName: String?, channelId: String?, title: String?, text: String?): AppRuleEntity? {
        if (packageName == null) return null
        val candidates = appRuleDao.findEnabledCandidates(RuleKind.BLACKLIST, packageName, channelId ?: AppRuleEntity.ALL_CHANNELS_ID)
        return candidates.firstOrNull { matchesTextPattern(it.textPattern, title, text, it.isNegated) }
    }
}
