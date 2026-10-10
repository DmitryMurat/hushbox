package com.hushbox.app.notification

import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.findUnconditionalMatchingRuleInMemory
import com.hushbox.app.data.repository.hasTextPatternRuleCandidateInMemory
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Подсказки для hide до extras: пакет/канал/категория, без title/text.
 * Нужны [NotificationHideFastPath.resolveWithoutContent].
 */
data class ContentFreeHideHints(
    val isEmergencyPackage: Boolean,
    val isCriticalPackage: Boolean,
    val isCallOrAlarmCategory: Boolean,
    val hasUnconditionalBlacklist: Boolean,
    val hasUnconditionalWhitelist: Boolean,
    val hasTextPatternWhitelistCandidate: Boolean,
    /** Пакет из seed SMS — независимо от soft/hard CRITICAL. */
    val isSmsPackage: Boolean = false,
)

/**
 * Результат гейтинга [HushboxNotificationListenerService.onNotificationPosted] — всё, что
 * [NotificationIngestionUseCase.ingest] не может определить сам по значениям
 * `StatusBarNotification`/`RankingMap`, а требует похода в [CriticalPackageRepository]/
 * [AppWhitelistRuleRepository]/[AppBlacklistRuleRepository].
 */
data class PostedNotificationGateResult(
    val isSystemNotification: Boolean,
    val isCriticalPackage: Boolean,
    val isEmergencyPackage: Boolean,
    val isCallOrAlarmCategory: Boolean,
    val rawRulePriority: Priority?,
    val isBlacklisted: Boolean,
    /** id сработавшего whitelist- или blacklist-правила (взаимоисключающе на практике) — для
     *  [NotificationIngestionUseCase.ingest], который логирует его в [com.hushbox.app.data.local.NotificationEventEntity.ruleId]. */
    val matchedRuleId: Long?,
    /** У совпавшего blacklist-правила есть textPattern — hide нельзя кэшировать только по pkg+channel. */
    val matchedBlacklistHasTextPattern: Boolean = false,
    /** У совпавшего whitelist-правила есть textPattern — show нельзя кэшировать только по pkg+channel. */
    val matchedWhitelistHasTextPattern: Boolean = false,
    /** Пакет из seed SMS — независимо от soft/hard CRITICAL ([isCriticalPackage]). */
    val isSmsPackage: Boolean = false,
)

/**
 * Вынесен из [HushboxNotificationListenerService] — определение системности/критичности пакета,
 * совпадения с allowlist/blacklist-правилом. Раньше жило прямо в `onNotificationPosted`, смешивая
 * бизнес-правила (какие пакеты critical/emergency/clock, как это комбинируется в SYSTEM) с разбором
 * `StatusBarNotification` и вызовом [NotificationIngestionUseCase] — из-за чего этот путь нельзя было
 * протестировать иначе, чем через отдельные чистые функции ([isSystemNotification], [isRingingClockAlarm]).
 */
@Singleton
class PostedNotificationGate @Inject constructor(
    private val criticalPackageRepository: CriticalPackageRepository,
    private val appWhitelistRuleRepository: AppWhitelistRuleRepository,
    private val appBlacklistRuleRepository: AppBlacklistRuleRepository,
    private val processingStateStore: ProcessingStateStore,
) {
    suspend fun resolve(
        packageName: String,
        channelId: String?,
        title: String?,
        text: String?,
        notificationCategory: String?,
        isUnhideableNotification: Boolean,
        isSystemPackage: Boolean,
    ): PostedNotificationGateResult {
        // Cell Broadcast/WEA-приёмник — единственный пакетный тип, который должен пробить даже
        // ветку SYSTEM/isUnhideable (см. isSystemNotification — самый первый оверрайд из всех).
        val appType = criticalPackageRepository.lookup(packageName)
        val isEmergencyPackage = appType == CriticalAppType.EMERGENCY
        // Часы — не CRITICAL-оверрайд, а всегда SYSTEM, поэтому исключены из isCriticalPackage.
        val isClockPackage = appType == CriticalAppType.CLOCK
        // Часы шлют два разных уведомления под одним пакетом: постоянный фоновый статус ("следующий
        // будильник во столько") и реально звонящий будильник (category=alarm). Первое уходит в
        // "Системные", второе — доходит до классификатора и становится CRITICAL через isCallOrAlarmCategory.
        val isRingingClockAlarm = isRingingClockAlarm(isClockPackage, notificationCategory)
        val isSmsPackage = appType == CriticalAppType.SMS
        // Жёсткая критичность таблицы (включая SMS) — чтобы OEM Messages в /system не ушли в SYSTEM.
        val hardCriticalPackage = appType != null && !isClockPackage && !isEmergencyPackage
        // Soft SMS: тумблер ON — не форсируем CRITICAL пакетом; OTP ловит SensitiveKeywordMatcher.
        val isCriticalPackage = hardCriticalPackage &&
            !(isSmsPackage && processingStateStore.smsProcessingEnabled.value)
        val isSystemNotification = isSystemNotification(
            isUnhideableNotification,
            isClockPackage,
            isRingingClockAlarm,
            isEmergencyPackage,
            isSystemPackage,
            hardCriticalPackage,
        )

        val whitelistRule = appWhitelistRuleRepository.findMatchingRule(packageName, channelId, title, text)
        val blacklistRule = appBlacklistRuleRepository.findMatchingRule(packageName, channelId, title, text)

        return PostedNotificationGateResult(
            isSystemNotification = isSystemNotification,
            isCriticalPackage = isCriticalPackage,
            isEmergencyPackage = isEmergencyPackage,
            isCallOrAlarmCategory = isCallOrAlarmCategory(notificationCategory),
            rawRulePriority = whitelistRule?.priority,
            isBlacklisted = blacklistRule != null,
            matchedRuleId = whitelistRule?.id ?: blacklistRule?.id,
            matchedBlacklistHasTextPattern = !blacklistRule?.textPattern.isNullOrBlank(),
            matchedWhitelistHasTextPattern = !whitelistRule?.textPattern.isNullOrBlank(),
            isSmsPackage = isSmsPackage,
        )
    }

    /** Прогрев белого списка до первых колбэков, чтобы тихий режим глушил без Room на главном потоке. */
    suspend fun ensureWhitelistPeekLoaded() {
        appWhitelistRuleRepository.ensureCacheLoaded()
    }

    /** Белый и чёрный списки в памяти до первых колбэков — content-free hide без прыжка на IO. */
    suspend fun ensurePeekRulesLoaded() {
        ensureWhitelistPeekLoaded()
        appBlacklistRuleRepository.ensureCacheLoaded()
    }

    /**
     * Белый список и тип пакета из памяти. null — кэш холодный, с этого потока Room не открывать.
     */
    fun quietModePeekFacts(packageName: String, channelId: String?): QuietModePeekFacts? {
        if (!criticalPackageRepository.isCacheReady()) return null
        val rules = appWhitelistRuleRepository.peekCachedRules() ?: return null
        return QuietModePeekFacts(
            appType = criticalPackageRepository.cachedLookup(packageName),
            hasUnconditionalWhitelist =
                findUnconditionalMatchingRuleInMemory(rules, packageName, channelId) != null,
            hasTextPatternWhitelistCandidate =
                hasTextPatternRuleCandidateInMemory(rules, packageName, channelId),
        )
    }

    /**
     * Гейт без title/text — для `cancelNotification` до unparcel extras.
     * Не читает содержимое уведомления; negated/textPattern-правила сюда не входят.
     */
    suspend fun contentFreeHints(
        packageName: String,
        channelId: String?,
        notificationCategory: String?,
    ): ContentFreeHideHints = contentFreeHintsFrom(
        appType = criticalPackageRepository.lookup(packageName),
        notificationCategory = notificationCategory,
        smsProcessingEnabled = processingStateStore.smsProcessingEnabled.value,
        hasUnconditionalBlacklist =
            appBlacklistRuleRepository.findUnconditionalMatchingRule(packageName, channelId) != null,
        hasUnconditionalWhitelist =
            appWhitelistRuleRepository.findUnconditionalMatchingRule(packageName, channelId) != null,
        hasTextPatternWhitelistCandidate =
            appWhitelistRuleRepository.hasTextPatternRuleCandidate(packageName, channelId),
    )

    /**
     * То же, что [contentFreeHints], только из уже прогретых кэшей.
     * null — кэш холодный, Room с потока колбэка не открывать.
     */
    fun contentFreeHintsCached(
        packageName: String,
        channelId: String?,
        notificationCategory: String?,
    ): ContentFreeHideHints? {
        if (!criticalPackageRepository.isCacheReady()) return null
        val blacklist = appBlacklistRuleRepository.peekCachedRules() ?: return null
        val whitelist = appWhitelistRuleRepository.peekCachedRules() ?: return null
        return contentFreeHintsFrom(
            appType = criticalPackageRepository.cachedLookup(packageName),
            notificationCategory = notificationCategory,
            smsProcessingEnabled = processingStateStore.smsProcessingEnabled.value,
            hasUnconditionalBlacklist =
                findUnconditionalMatchingRuleInMemory(blacklist, packageName, channelId) != null,
            hasUnconditionalWhitelist =
                findUnconditionalMatchingRuleInMemory(whitelist, packageName, channelId) != null,
            hasTextPatternWhitelistCandidate =
                hasTextPatternRuleCandidateInMemory(whitelist, packageName, channelId),
        )
    }
}

internal fun contentFreeHintsFrom(
    appType: CriticalAppType?,
    notificationCategory: String?,
    smsProcessingEnabled: Boolean,
    hasUnconditionalBlacklist: Boolean,
    hasUnconditionalWhitelist: Boolean,
    hasTextPatternWhitelistCandidate: Boolean,
): ContentFreeHideHints {
    val isEmergencyPackage = appType == CriticalAppType.EMERGENCY
    val isClockPackage = appType == CriticalAppType.CLOCK
    val isSmsPackage = appType == CriticalAppType.SMS
    val hardCriticalPackage = appType != null && !isClockPackage && !isEmergencyPackage
    val isCriticalPackage = hardCriticalPackage && !(isSmsPackage && smsProcessingEnabled)
    return ContentFreeHideHints(
        isEmergencyPackage = isEmergencyPackage,
        isCriticalPackage = isCriticalPackage,
        isCallOrAlarmCategory = isCallOrAlarmCategory(notificationCategory),
        hasUnconditionalBlacklist = hasUnconditionalBlacklist,
        hasUnconditionalWhitelist = hasUnconditionalWhitelist,
        hasTextPatternWhitelistCandidate = hasTextPatternWhitelistCandidate,
        isSmsPackage = isSmsPackage,
    )
}
