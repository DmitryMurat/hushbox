package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Приоритет из включённого allowlist-правила [gateRulePriority] с учётом тумблера
 * `ignoreAllowlistNotifications` — гейтится только `IMPORTANT`: это эскалация («форсировать
 * важно»), которая должна оставаться выключенной, пока пользователь явно не выключит игнорирование
 * уведомлений из белого списка (то же самое поведение, что было раньше). Форма правил больше не
 * даёт выбрать `LOW`, но у правил, заведённых до этого, значение в БД могло остаться `LOW`
 * (миграция старых записей не делалась) — для них поведение прежнее: `LOW` никогда не гейтится,
 * иначе при включённом тумблере уведомление, которое пользователь явно понизил, тихо потеряло бы
 * этот оверрайд (не «пропало бы» совсем — это касается только отображаемого приоритета, не
 * сохранения в БД, — но вернулось бы к обычной классификации без предупреждения).
 */
fun gateRulePriority(rulePriority: Priority?, ignoreAllowlistNotifications: Boolean): Priority? =
    if (rulePriority == Priority.IMPORTANT && ignoreAllowlistNotifications) null else rulePriority

/**
 * Уведомление из белого списка (см. [com.hushbox.app.data.local.NotificationEntity.isWhitelisted])
 * целиком скрыто тумблером `ignoreAllowlistNotifications` — единственная точка, которую должны
 * использовать все потребители, решающие «показывать ли это уведомление вообще» (вкладки/история —
 * см. `NotificationFeedViewModel.notifications` — и сводный счётчик в статус-баре, см.
 * `HushboxStatusNotifier.countLow`), чтобы не разойтись друг с другом, как это уже один раз
 * произошло: счётчик считал уведомление, которое вкладки уже прятали.
 */
fun NotificationEntity.isHiddenByAllowlistToggle(ignoreAllowlistNotifications: Boolean): Boolean =
    isWhitelisted && ignoreAllowlistNotifications

/** Правила приоритета «пакет(+канал) → IMPORTANT» — см. [AppRuleEntity]. */
interface AppRuleRepository {
    fun observeRules(): Flow<List<AppRuleEntity>>
    suspend fun upsertRule(entity: AppRuleEntity)
    suspend fun deleteRule(packageName: String, channelId: String)
    suspend fun setRuleEnabled(packageName: String, channelId: String, enabled: Boolean)

    /**
     * Приоритет включённого правила для (packageName, channelId) — точным каналом либо «Все
     * каналы» — БЕЗ учёта тумблера `ignoreAllowlistNotifications` (см. [gateRulePriority] для
     * гейтящей версии). `null`, если подходящего правила нет.
     */
    suspend fun findEnabledRulePriority(packageName: String?, channelId: String?): Priority?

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

    override suspend fun findEnabledRulePriority(packageName: String?, channelId: String?): Priority? =
        if (packageName == null) null else appRuleDao.findEnabledPriority(packageName, channelId ?: AppRuleEntity.ALL_CHANNELS_ID)

    override suspend fun ruleExists(packageName: String, channelId: String): Boolean =
        appRuleDao.exists(packageName, channelId)

    override fun observeDistinctPackagesForRules(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override suspend fun getChannelsSeenFor(packageName: String): List<String> =
        notificationFeatureDao.findDistinctChannelsForPackage(packageName)
}
