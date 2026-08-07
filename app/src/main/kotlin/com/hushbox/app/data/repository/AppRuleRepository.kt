package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationFeatureDao
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Allowlist-правила «показывать всегда» по паре пакет+канал — см. [AppRuleEntity]. */
interface AppRuleRepository {
    fun observeRules(): Flow<List<AppRuleEntity>>
    suspend fun upsertRule(entity: AppRuleEntity)
    suspend fun deleteRule(packageName: String, channelId: String)
    suspend fun setRuleEnabled(packageName: String, channelId: String, enabled: Boolean)

    /** Совпадает ли (packageName, channelId) с включённым правилом — точным каналом либо «Все каналы». */
    suspend fun matchesEnabledRule(packageName: String?, channelId: String?): Boolean

    /** Существует ли уже правило с точно такой парой (packageName, channelId). */
    suspend fun ruleExists(packageName: String, channelId: String): Boolean

    /** Уникальные пакеты, уже встречавшиеся в истории оповещений — источник для выбора приложения в форме правила. */
    fun observeDistinctPackagesForRules(): Flow<List<String>>

    /** Уникальные каналы данного пакета, уже встречавшиеся в истории оповещений — источник для выбора канала в форме правила. */
    suspend fun getChannelsSeenFor(packageName: String): List<String>
}

@Singleton
class AppRuleRepositoryImpl @Inject constructor(
    private val appRuleDao: AppRuleDao,
    private val notificationDao: NotificationDao,
    private val notificationFeatureDao: NotificationFeatureDao,
) : AppRuleRepository {

    override fun observeRules(): Flow<List<AppRuleEntity>> = appRuleDao.observeAll()

    override suspend fun upsertRule(entity: AppRuleEntity) = appRuleDao.upsert(entity)

    override suspend fun deleteRule(packageName: String, channelId: String) = appRuleDao.delete(packageName, channelId)

    override suspend fun setRuleEnabled(packageName: String, channelId: String, enabled: Boolean) =
        appRuleDao.setEnabled(packageName, channelId, enabled)

    override suspend fun matchesEnabledRule(packageName: String?, channelId: String?): Boolean =
        packageName != null && appRuleDao.matchesEnabled(packageName, channelId ?: AppRuleEntity.ALL_CHANNELS_ID)

    override suspend fun ruleExists(packageName: String, channelId: String): Boolean =
        appRuleDao.exists(packageName, channelId)

    override fun observeDistinctPackagesForRules(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override suspend fun getChannelsSeenFor(packageName: String): List<String> =
        notificationFeatureDao.findDistinctChannelsForPackage(packageName)
}
