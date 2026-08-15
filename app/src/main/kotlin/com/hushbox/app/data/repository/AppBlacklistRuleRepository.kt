package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppBlacklistRuleDao
import com.hushbox.app.data.local.AppBlacklistRuleEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationFeatureDao
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Правила скрытия «пакет(+канал) → всегда скрывать» — см. [AppBlacklistRuleEntity]. */
interface AppBlacklistRuleRepository {
    fun observeRules(): Flow<List<AppBlacklistRuleEntity>>
    suspend fun upsertRule(entity: AppBlacklistRuleEntity)
    suspend fun deleteRule(id: Long)
    suspend fun setRuleEnabled(id: Long, enabled: Boolean)

    /**
     * Есть ли включённое правило чёрного списка для (packageName, channelId) — точным каналом либо
     * «Все каналы». Если у подходящего правила задан [AppBlacklistRuleEntity.textPattern], оно
     * применяется, только когда [title]/[text] содержат эту подстроку (см. [matchesTextPattern]).
     */
    suspend fun isRuleEnabled(packageName: String?, channelId: String?, title: String? = null, text: String? = null): Boolean

    /** Есть ли уже правило с такой же (packageName, channelId, textPattern) — см. [AppRuleRepository.ruleExists]. */
    suspend fun ruleExists(packageName: String, channelId: String, textPattern: String?, excludeId: Long = 0): Boolean

    /** Уникальные пакеты, уже встречавшиеся в истории оповещений — источник для выбора приложения в форме правила. */
    fun observeDistinctPackagesForRules(): Flow<List<String>>

    /** Уникальные каналы данного пакета, уже встречавшиеся в истории оповещений — источник для выбора канала в форме правила. */
    suspend fun getChannelsSeenFor(packageName: String): List<String>
}

@Singleton
class AppBlacklistRuleRepositoryImpl @Inject constructor(
    private val appBlacklistRuleDao: AppBlacklistRuleDao,
    private val notificationDao: NotificationDao,
    private val notificationFeatureDao: NotificationFeatureDao,
) : AppBlacklistRuleRepository {

    override fun observeRules(): Flow<List<AppBlacklistRuleEntity>> = appBlacklistRuleDao.observeAll()

    override suspend fun upsertRule(entity: AppBlacklistRuleEntity) = appBlacklistRuleDao.upsert(entity)

    override suspend fun deleteRule(id: Long) = appBlacklistRuleDao.delete(id)

    override suspend fun setRuleEnabled(id: Long, enabled: Boolean) = appBlacklistRuleDao.setEnabled(id, enabled)

    override suspend fun isRuleEnabled(packageName: String?, channelId: String?, title: String?, text: String?): Boolean {
        if (packageName == null) return false
        val candidates = appBlacklistRuleDao.findEnabledCandidates(packageName, channelId ?: AppBlacklistRuleEntity.ALL_CHANNELS_ID)
        return candidates.any { matchesTextPattern(it.textPattern, title, text) }
    }

    override suspend fun ruleExists(packageName: String, channelId: String, textPattern: String?, excludeId: Long): Boolean {
        val normalized = normalizeTextPattern(textPattern)
        return appBlacklistRuleDao.findByAppChannel(packageName, channelId, excludeId)
            .any { normalizeTextPattern(it.textPattern) == normalized }
    }

    override fun observeDistinctPackagesForRules(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override suspend fun getChannelsSeenFor(packageName: String): List<String> =
        notificationFeatureDao.findDistinctChannelsForPackage(packageName)
}
