package com.hushbox.app.notification

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Early-exit и cache lookup для hide до полного [NotificationIngestionUseCase.decide].
 * Не заменяет decide для записи в БД — только ускоряет `cancelNotification`.
 */
@Singleton
class NotificationHideFastPath @Inject constructor(
    private val hideDecisionCache: HideDecisionCache,
    private val quietModeStateStore: QuietModeStateStore,
) {

    sealed class Outcome {
        /** Скрыть сейчас; [cacheable] — можно запомнить для pkg+channel без template. */
        data class Hide(val cacheable: Boolean) : Outcome()

        /** Точно не скрывать по правилам/критичности. */
        data class Show(val cacheable: Boolean) : Outcome()

        /** Нужен полный decide. */
        data object Unknown : Outcome()
    }

    fun resolve(
        packageName: String,
        channelId: String?,
        gate: PostedNotificationGateResult,
    ): Outcome {
        // WEA/Cell Broadcast — выше blacklist (как в NotificationClassifier).
        if (gate.isEmergencyPackage) {
            hideDecisionCache.put(packageName, channelId, CachedHideDecision.SHOW)
            return Outcome.Show(cacheable = true)
        }

        if (gate.isBlacklisted) {
            val cacheable = !gate.matchedBlacklistHasTextPattern
            if (cacheable) {
                hideDecisionCache.put(packageName, channelId, CachedHideDecision.HIDE)
            }
            return Outcome.Hide(cacheable = cacheable)
        }

        if (gate.isCriticalPackage || gate.isCallOrAlarmCategory) {
            hideDecisionCache.put(packageName, channelId, CachedHideDecision.SHOW)
            return Outcome.Show(cacheable = true)
        }

        val isWhitelisted = gate.rawRulePriority == Priority.IMPORTANT
        if (isQuietModeMuted(
                quietModeStateStore = quietModeStateStore,
                isWhitelisted = isWhitelisted,
                isCriticalPackage = gate.isCriticalPackage,
                isEmergencyPackage = gate.isEmergencyPackage,
                isCallOrAlarmCategory = gate.isCallOrAlarmCategory,
            )
        ) {
            hideDecisionCache.put(packageName, channelId, CachedHideDecision.HIDE)
            return Outcome.Hide(cacheable = true)
        }

        if (isWhitelisted) {
            val cacheable = !gate.matchedWhitelistHasTextPattern
            if (cacheable) {
                hideDecisionCache.put(packageName, channelId, CachedHideDecision.SHOW)
            }
            return Outcome.Show(cacheable = cacheable)
        }

        when (hideDecisionCache.get(packageName, channelId)) {
            CachedHideDecision.HIDE -> return Outcome.Hide(cacheable = false)
            CachedHideDecision.SHOW -> return Outcome.Show(cacheable = false)
            null -> Unit
        }

        return Outcome.Unknown
    }

    /**
     * Hide по пакету+каналу+категории, без extras.
     * Unconditional blacklist и тихий режим (когда whitelist без текста уже ясен).
     * Emergency бьёт blacklist. Critical/call не quiet-hide: text-pattern blacklist ещё неизвестен.
     */
    fun resolveWithoutContent(
        packageName: String,
        channelId: String?,
        hints: ContentFreeHideHints,
    ): Outcome = resolveHideWithoutContent(
        packageName = packageName,
        channelId = channelId,
        hints = hints,
        hideDecisionCache = hideDecisionCache,
        quietModeStateStore = quietModeStateStore,
    )

    /**
     * Lookup кэша hide **до** гейта и extras: повторный spam-канал можно снять из шторки
     * без правил и PackageManager. Не прячет call/alarm (категория не в ключе кэша) и
     * ongoing/no-clear (cancel на них no-op, а pending испортил бы removal).
     */
    fun peekCachedHide(
        packageName: String,
        channelId: String?,
        isCallOrAlarm: Boolean,
        isUnhideable: Boolean = false,
    ): Boolean = shouldPeekCancelCachedHide(
        cached = hideDecisionCache.get(packageName, channelId),
        isCallOrAlarm = isCallOrAlarm,
        isUnhideable = isUnhideable,
    )

    fun rememberDecision(
        packageName: String,
        channelId: String?,
        shouldHide: Boolean,
        templateId: String?,
    ) {
        val decision = if (shouldHide) CachedHideDecision.HIDE else CachedHideDecision.SHOW
        // Без text-pattern правил кэшируем и «голый» pkg+channel, и ключ с template.
        hideDecisionCache.put(packageName, channelId, decision, templateId = null)
        if (!templateId.isNullOrBlank()) {
            hideDecisionCache.put(packageName, channelId, decision, templateId = templateId)
        }
    }
}

/** Стражи peek-cancel по кэшу HIDE — без гейта и без текста. */
internal fun shouldPeekCancelCachedHide(
    cached: CachedHideDecision?,
    isCallOrAlarm: Boolean,
    isUnhideable: Boolean,
): Boolean = !isUnhideable && !isCallOrAlarm && cached == CachedHideDecision.HIDE

/**
 * Hide до extras: только решения, которым не нужен title/text.
 */
internal fun resolveHideWithoutContent(
    packageName: String,
    channelId: String?,
    hints: ContentFreeHideHints,
    hideDecisionCache: HideDecisionCache,
    quietModeStateStore: QuietModeStateStore,
): NotificationHideFastPath.Outcome {
    if (hints.isEmergencyPackage) {
        hideDecisionCache.put(packageName, channelId, CachedHideDecision.SHOW)
        return NotificationHideFastPath.Outcome.Show(cacheable = true)
    }

    if (hints.hasUnconditionalBlacklist) {
        hideDecisionCache.put(packageName, channelId, CachedHideDecision.HIDE)
        return NotificationHideFastPath.Outcome.Hide(cacheable = true)
    }

    // Critical/звонок: text-pattern blacklist ещё может скрыть — extras обязательны.
    if (hints.isCriticalPackage || hints.isCallOrAlarmCategory) {
        return NotificationHideFastPath.Outcome.Unknown
    }

    val respectWhitelist = quietModeStateStore.respectWhitelist.value
    if (respectWhitelist && hints.hasTextPatternWhitelistCandidate) {
        return NotificationHideFastPath.Outcome.Unknown
    }

    if (isQuietModeMuted(
            quietModeStateStore = quietModeStateStore,
            isWhitelisted = hints.hasUnconditionalWhitelist,
            isCriticalPackage = false,
            isEmergencyPackage = false,
            isCallOrAlarmCategory = false,
        )
    ) {
        hideDecisionCache.put(packageName, channelId, CachedHideDecision.HIDE)
        return NotificationHideFastPath.Outcome.Hide(cacheable = true)
    }

    return NotificationHideFastPath.Outcome.Unknown
}

/**
 * Та же логика тихого режима, что в [NotificationIngestionUseCase] — вынесена, чтобы
 * early-exit и decide не расходились.
 */
internal fun isQuietModeMuted(
    quietModeStateStore: QuietModeStateStore,
    isWhitelisted: Boolean,
    isCriticalPackage: Boolean,
    isEmergencyPackage: Boolean,
    isCallOrAlarmCategory: Boolean,
): Boolean {
    if (isCriticalPackage || isEmergencyPackage || isCallOrAlarmCategory) return false
    if (isWhitelisted && quietModeStateStore.respectWhitelist.value) return false
    return quietModeStateStore.isActiveNow()
}
