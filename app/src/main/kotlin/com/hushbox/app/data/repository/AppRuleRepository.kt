package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Приоритет из включённого allowlist-правила [gateRulePriority] с учётом тумблера "Обработка
 * правил" (`processRuleNotifications`) — гейтится только `IMPORTANT`: это эскалация («форсировать
 * важно»), которая работает, только пока тумблер включён (то же самое поведение, что было раньше,
 * под старым названием и обратной полярностью). Форма правил больше не даёт выбрать `LOW`, но у
 * правил, заведённых до этого, значение в БД могло остаться `LOW` (миграция старых записей не
 * делалась) — для них поведение прежнее: `LOW` никогда не гейтится, иначе при выключенном тумблере
 * уведомление, которое пользователь явно понизил, тихо потеряло бы этот оверрайд (не «пропало бы»
 * совсем — это касается только отображаемого приоритета, не сохранения в БД, — но вернулось бы к
 * обычной классификации без предупреждения).
 */
fun gateRulePriority(rulePriority: Priority?, processRuleNotifications: Boolean): Priority? =
    if (rulePriority == Priority.IMPORTANT && !processRuleNotifications) null else rulePriority

/** Правила приоритета «пакет(+канал) → IMPORTANT» — см. [AppRuleEntity]. */
interface AppRuleRepository {
    fun observeRules(): Flow<List<AppRuleEntity>>
    suspend fun upsertRule(entity: AppRuleEntity)
    suspend fun deleteRule(id: Long)
    suspend fun setRuleEnabled(id: Long, enabled: Boolean)

    /**
     * Приоритет включённого правила для (packageName, channelId) — точным каналом либо «Все
     * каналы» — БЕЗ учёта тумблера `processRuleNotifications` (см. [gateRulePriority] для
     * гейтящей версии). Если у подходящего правила задан [AppRuleEntity.textPattern], оно
     * применяется, только когда [title]/[text] содержат эту подстроку (см. [matchesTextPattern]) —
     * иначе как будто правила нет вовсе. `null`, если подходящего правила нет.
     */
    suspend fun findEnabledRulePriority(packageName: String?, channelId: String?, title: String? = null, text: String? = null): Priority?

    /**
     * Есть ли уже правило с такой же (packageName, channelId, textPattern) — сравнение textPattern
     * без учёта регистра/пробелов, как и матчинг ([matchesTextPattern]); `null`/пустой textPattern
     * считается одним и тем же "пустым" условием. [excludeId] — id редактируемого правила, чтобы не
     * считать его дубликатом самого себя.
     */
    suspend fun ruleExists(packageName: String, channelId: String, textPattern: String?, excludeId: Long = 0): Boolean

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

    override suspend fun deleteRule(id: Long) = appRuleDao.delete(id)

    override suspend fun setRuleEnabled(id: Long, enabled: Boolean) = appRuleDao.setEnabled(id, enabled)

    override suspend fun findEnabledRulePriority(packageName: String?, channelId: String?, title: String?, text: String?): Priority? {
        if (packageName == null) return null
        val candidates = appRuleDao.findEnabledCandidates(packageName, channelId ?: AppRuleEntity.ALL_CHANNELS_ID)
        return candidates.firstOrNull { matchesTextPattern(it.textPattern, title, text) }?.priority
    }

    override suspend fun ruleExists(packageName: String, channelId: String, textPattern: String?, excludeId: Long): Boolean {
        val normalized = normalizeTextPattern(textPattern)
        return appRuleDao.findByAppChannel(packageName, channelId, excludeId)
            .any { normalizeTextPattern(it.textPattern) == normalized }
    }

    override fun observeDistinctPackagesForRules(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override suspend fun getChannelsSeenFor(packageName: String): List<String> =
        notificationFeatureDao.findDistinctChannelsForPackage(packageName)
}
