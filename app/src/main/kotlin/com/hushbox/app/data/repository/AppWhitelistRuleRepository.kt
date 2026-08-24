package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.notification.Priority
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

/** Правила приоритета «пакет(+канал) → IMPORTANT» — строки [AppRuleEntity] с `kind == RuleKind.WHITELIST`. */
interface AppWhitelistRuleRepository : AppRuleRepository {
    /**
     * Приоритет включённого правила для (packageName, channelId) — точным каналом либо «Все
     * каналы» — БЕЗ учёта тумблера `processRuleNotifications` (см. [gateRulePriority] для
     * гейтящей версии). Если у подходящего правила задан [AppRuleEntity.textPattern], оно
     * применяется, только когда [title]/[text] содержат эту подстроку (см. [matchesTextPattern]) —
     * иначе как будто правила нет вовсе. `null`, если подходящего правила нет.
     */
    suspend fun findEnabledRulePriority(packageName: String?, channelId: String?, title: String? = null, text: String? = null): Priority?

    /**
     * То же совпадение, что и [findEnabledRulePriority], но возвращает [AppRuleEntity.id]
     * сработавшего правила вместо его приоритета — для логирования в [com.hushbox.app.data.local.NotificationEventEntity.ruleId]
     * (дашборд «Эффективность правил»). `null`, если подходящего правила нет.
     */
    suspend fun findEnabledRuleId(packageName: String?, channelId: String?, title: String? = null, text: String? = null): Long?
}

/**
 * Тот же алгоритм выбора правила, что и [AppRuleDao.findEnabledCandidates] + `firstOrNull` по
 * [matchesTextPattern] в [AppWhitelistRuleRepositoryImpl.findEnabledRulePriority], но по уже
 * загруженному в память списку [enabledWhitelistRules] вместо отдельного запроса к БД на каждый
 * вызов — для мест, которые считают приоритет пакетно по многим уведомлениям сразу (см.
 * [com.hushbox.app.notification.HushboxStatusNotifier.countLow]). [enabledWhitelistRules] должен
 * быть уже отфильтрован до `kind == WHITELIST && enabled == true` (как
 * [AppWhitelistRuleRepository.observeRules] + `.filter { it.enabled }`).
 */
internal fun findEnabledRulePriorityInMemory(
    enabledWhitelistRules: List<AppRuleEntity>,
    packageName: String?,
    channelId: String?,
    title: String?,
    text: String?,
): Priority? {
    if (packageName == null) return null
    val effectiveChannelId = channelId ?: AppRuleEntity.ALL_CHANNELS_ID
    val candidates = enabledWhitelistRules
        .asSequence()
        .filter { it.packageName == packageName && (it.channelId == effectiveChannelId || it.channelId == AppRuleEntity.ALL_CHANNELS_ID) }
        .sortedWith(
            compareByDescending<AppRuleEntity> { it.channelId == effectiveChannelId }
                .thenByDescending { it.textPattern != null },
        )
    return candidates.firstOrNull { matchesTextPattern(it.textPattern, title, text, it.isNegated) }?.priority
}

@Singleton
class AppWhitelistRuleRepositoryImpl @Inject constructor(
    appRuleDao: AppRuleDao,
    notificationDao: NotificationDao,
    notificationFeatureDao: NotificationFeatureDao,
) : BaseAppRuleRepositoryImpl(appRuleDao, notificationDao, notificationFeatureDao, RuleKind.WHITELIST),
    AppWhitelistRuleRepository {

    override suspend fun findEnabledRulePriority(packageName: String?, channelId: String?, title: String?, text: String?): Priority? =
        findMatchingRule(packageName, channelId, title, text)?.priority

    override suspend fun findEnabledRuleId(packageName: String?, channelId: String?, title: String?, text: String?): Long? =
        findMatchingRule(packageName, channelId, title, text)?.id

    private suspend fun findMatchingRule(packageName: String?, channelId: String?, title: String?, text: String?): AppRuleEntity? {
        if (packageName == null) return null
        val candidates = appRuleDao.findEnabledCandidates(RuleKind.WHITELIST, packageName, channelId ?: AppRuleEntity.ALL_CHANNELS_ID)
        return candidates.firstOrNull { matchesTextPattern(it.textPattern, title, text, it.isNegated) }
    }
}
