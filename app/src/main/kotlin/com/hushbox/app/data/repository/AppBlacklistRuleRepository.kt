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
}

@Singleton
class AppBlacklistRuleRepositoryImpl @Inject constructor(
    appRuleDao: AppRuleDao,
    notificationDao: NotificationDao,
    notificationFeatureDao: NotificationFeatureDao,
) : BaseAppRuleRepositoryImpl(appRuleDao, notificationDao, notificationFeatureDao, RuleKind.BLACKLIST),
    AppBlacklistRuleRepository {

    override suspend fun isRuleEnabled(packageName: String?, channelId: String?, title: String?, text: String?): Boolean {
        if (packageName == null) return false
        val candidates = appRuleDao.findEnabledCandidates(RuleKind.BLACKLIST, packageName, channelId ?: AppRuleEntity.ALL_CHANNELS_ID)
        return candidates.any { matchesTextPattern(it.textPattern, title, text) }
    }
}
