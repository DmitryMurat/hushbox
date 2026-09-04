package com.hushbox.app.notification

import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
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
        val isCriticalPackage = appType != null && !isClockPackage && !isEmergencyPackage
        val isSystemNotification = isSystemNotification(
            isUnhideableNotification,
            isClockPackage,
            isRingingClockAlarm,
            isEmergencyPackage,
            isSystemPackage,
            isCriticalPackage,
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
    ): ContentFreeHideHints {
        val appType = criticalPackageRepository.lookup(packageName)
        val isEmergencyPackage = appType == CriticalAppType.EMERGENCY
        val isClockPackage = appType == CriticalAppType.CLOCK
        val isCriticalPackage = appType != null && !isClockPackage && !isEmergencyPackage
        return ContentFreeHideHints(
            isEmergencyPackage = isEmergencyPackage,
            isCriticalPackage = isCriticalPackage,
            isCallOrAlarmCategory = isCallOrAlarmCategory(notificationCategory),
            hasUnconditionalBlacklist =
                appBlacklistRuleRepository.findUnconditionalMatchingRule(packageName, channelId) != null,
            hasUnconditionalWhitelist =
                appWhitelistRuleRepository.findUnconditionalMatchingRule(packageName, channelId) != null,
            hasTextPatternWhitelistCandidate =
                appWhitelistRuleRepository.hasTextPatternRuleCandidate(packageName, channelId),
        )
    }
}
