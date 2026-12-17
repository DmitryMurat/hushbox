package com.hushbox.app.notification

import android.app.NotificationManager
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
        /**
         * Скрыть сейчас. [snooze] — рейтинговое «Скрытые» (уснуть), иначе снять сразу.
         * [cacheable] — можно запомнить для pkg+channel без template.
         */
        data class Hide(val cacheable: Boolean, val snooze: Boolean = false) : Outcome()

        /** Точно не скрывать по правилам/критичности. */
        data class Show(val cacheable: Boolean) : Outcome()

        /** Нужен полный decide. */
        data object Unknown : Outcome()
    }

    fun resolve(
        packageName: String,
        channelId: String?,
        gate: PostedNotificationGateResult,
        templateId: String? = null,
    ): Outcome {
        // WEA/Cell Broadcast — выше blacklist (как в NotificationClassifier).
        if (gate.isEmergencyPackage) {
            hideDecisionCache.put(packageName, channelId, CachedHideDecision.SHOW)
            return Outcome.Show(cacheable = true)
        }

        if (gate.isBlacklisted) {
            // 9B: для SMS никогда не кэшируем HIDE (peek не должен снимать по устаревшему hide).
            val cacheable = !gate.matchedBlacklistHasTextPattern && !gate.isSmsPackage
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
            if (!gate.isSmsPackage) {
                hideDecisionCache.put(packageName, channelId, CachedHideDecision.HIDE)
            }
            return Outcome.Hide(cacheable = !gate.isSmsPackage)
        }

        if (isWhitelisted) {
            val cacheable = !gate.matchedWhitelistHasTextPattern
            if (cacheable) {
                hideDecisionCache.put(packageName, channelId, CachedHideDecision.SHOW)
            }
            return Outcome.Show(cacheable = cacheable)
        }

        // Шаблонный snooze не лежит на голом канале: чужой текст того же канала его не видит.
        if (!templateId.isNullOrBlank()) {
            when (hideDecisionCache.get(packageName, channelId, templateId)) {
                CachedHideDecision.HIDE -> {
                    if (gate.isSmsPackage) return Outcome.Unknown
                    return Outcome.Hide(cacheable = false)
                }
                CachedHideDecision.SNOOZE -> {
                    if (gate.isSmsPackage) return Outcome.Unknown
                    return Outcome.Hide(cacheable = false, snooze = true)
                }
                CachedHideDecision.SHOW -> return Outcome.Show(cacheable = false)
                null -> Unit
            }
        }

        when (hideDecisionCache.get(packageName, channelId)) {
            CachedHideDecision.HIDE -> {
                // 9B: даже если в кэше остался HIDE — для SMS не доверяем peek/early-hide.
                if (gate.isSmsPackage) return Outcome.Unknown
                return Outcome.Hide(cacheable = false)
            }
            CachedHideDecision.SNOOZE -> {
                if (gate.isSmsPackage) return Outcome.Unknown
                return Outcome.Hide(cacheable = false, snooze = true)
            }
            // SHOW канала не перекрывает шаблон, которого в кэше ещё нет: его оценка
            // могла уйти в «Скрытые» отдельно от остальных текстов.
            CachedHideDecision.SHOW -> {
                if (!templateId.isNullOrBlank()) return Outcome.Unknown
                return Outcome.Show(cacheable = false)
            }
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
     * [isSmsPackage] — 9B: peek-HIDE для SMS отключён.
     */
    /**
     * Тихий режим на потоке колбэка, без Room. [facts] == null — кэш пакетов или белого списка
     * ещё холодный, глушить нельзя. Попадание пишется в кэш, следующий пост снимет [peekCachedHide].
     */
    fun peekQuietModeHide(
        packageName: String,
        channelId: String?,
        isCallOrAlarm: Boolean,
        isUnhideable: Boolean,
        isSmsPackage: Boolean,
        facts: QuietModePeekFacts,
    ): Boolean {
        if (!shouldPeekQuietModeHide(
                quietActive = quietModeStateStore.isActiveNow(),
                respectWhitelist = quietModeStateStore.respectWhitelist.value,
                isCallOrAlarm = isCallOrAlarm,
                isUnhideable = isUnhideable,
                isSmsPackage = isSmsPackage,
                appType = facts.appType,
                hasUnconditionalWhitelist = facts.hasUnconditionalWhitelist,
                hasTextPatternWhitelistCandidate = facts.hasTextPatternWhitelistCandidate,
            )
        ) {
            return false
        }
        hideDecisionCache.put(packageName, channelId, CachedHideDecision.HIDE)
        return true
    }

    fun peekCachedShade(
        packageName: String,
        channelId: String?,
        isCallOrAlarm: Boolean,
        isUnhideable: Boolean = false,
        isSmsPackage: Boolean = false,
    ): ShadePeek {
        if (isSmsPackage) return ShadePeek.NONE
        return shadePeekFromCache(
            cached = hideDecisionCache.getForPeekHide(packageName, channelId),
            isCallOrAlarm = isCallOrAlarm,
            isUnhideable = isUnhideable,
        )
    }

    fun peekCachedHide(
        packageName: String,
        channelId: String?,
        isCallOrAlarm: Boolean,
        isUnhideable: Boolean = false,
        isSmsPackage: Boolean = false,
    ): Boolean = peekCachedShade(
        packageName,
        channelId,
        isCallOrAlarm,
        isUnhideable,
        isSmsPackage,
    ) != ShadePeek.NONE

    /**
     * Важность канала LOW/MIN сама по себе шторку больше не снимает и в кэш не пишется:
     * первое уведомление остаётся, пока пользователь сам его не смахнёт.
     */
    @Suppress("UNUSED_PARAMETER")
    fun peekImportanceHide(
        packageName: String,
        channelId: String?,
        channelImportance: Int?,
        isCallOrAlarm: Boolean,
        isUnhideable: Boolean,
        hints: ContentFreeHideHints,
    ): Boolean = false

    /**
     * Запоминает решение шторки. [ShadeAction.LEAVE] не пишет HIDE на канал: низкая оценка
     * без смахиваний должна остаться видимой и у следующей копии.
     * Snooze только из-за шаблона пишется в ключ с [templateId], не на весь канал.
     */
    fun rememberDecision(
        packageName: String,
        channelId: String?,
        templateId: String?,
        isSmsPackage: Boolean = false,
        shadeAction: ShadeAction,
        channelDismissals: Double,
        templateDismissals: Double,
    ) {
        val write = shadeCacheWrite(
            shadeAction = shadeAction,
            channelDismissals = channelDismissals,
            templateDismissals = templateDismissals,
            hasTemplateId = !templateId.isNullOrBlank(),
        )
        if (write == ShadeCacheWrite.NONE) return
        // 9B: для SMS не пишем HIDE в кэш (и не прогреваем peek).
        if (isSmsPackage) return
        val decision = when (shadeAction) {
            ShadeAction.SNOOZE -> CachedHideDecision.SNOOZE
            ShadeAction.CANCEL -> CachedHideDecision.HIDE
            ShadeAction.LEAVE -> return
        }
        if (write == ShadeCacheWrite.CHANNEL) {
            hideDecisionCache.put(packageName, channelId, decision, templateId = null)
        }
        if (!templateId.isNullOrBlank()) {
            hideDecisionCache.put(packageName, channelId, decision, templateId = templateId)
        }
    }
}

/** Куда положить решение шторки. [NONE] — не кэшировать. */
internal enum class ShadeCacheWrite { NONE, CHANNEL, TEMPLATE_ONLY }

/**
 * [ShadeAction.LEAVE] не кэшируем. Snooze при нуле смахиваний канала и ненулевых смахиваниях
 * шаблона не должен прятать остальные тексты этого канала.
 */
internal fun shadeCacheWrite(
    shadeAction: ShadeAction,
    channelDismissals: Double,
    templateDismissals: Double,
    hasTemplateId: Boolean,
): ShadeCacheWrite {
    if (shadeAction == ShadeAction.LEAVE) return ShadeCacheWrite.NONE
    if (
        shadeAction == ShadeAction.SNOOZE &&
        channelDismissals <= 0.0 &&
        templateDismissals > 0.0 &&
        hasTemplateId
    ) {
        return ShadeCacheWrite.TEMPLATE_ONLY
    }
    return ShadeCacheWrite.CHANNEL
}

/** Факты для тихого режима на потоке колбэка. Собирает [PostedNotificationGate.quietModePeekFacts]. */
data class QuietModePeekFacts(
    val appType: CriticalAppType?,
    val hasUnconditionalWhitelist: Boolean,
    val hasTextPatternWhitelistCandidate: Boolean,
)

/**
 * Глушить ли тихим режимом до extras и до корутины.
 * SMS, critical (кроме часов), emergency, звонок и белый список при включённом respectWhitelist — нет.
 */
internal fun shouldPeekQuietModeHide(
    quietActive: Boolean,
    respectWhitelist: Boolean,
    isCallOrAlarm: Boolean,
    isUnhideable: Boolean,
    isSmsPackage: Boolean,
    appType: CriticalAppType?,
    hasUnconditionalWhitelist: Boolean,
    hasTextPatternWhitelistCandidate: Boolean,
): Boolean {
    if (!quietActive || isUnhideable || isCallOrAlarm || isSmsPackage) return false
    if (appType == CriticalAppType.EMERGENCY) return false
    val hardCritical = appType != null &&
        appType != CriticalAppType.CLOCK &&
        appType != CriticalAppType.EMERGENCY
    if (hardCritical) return false
    if (respectWhitelist && (hasUnconditionalWhitelist || hasTextPatternWhitelistCandidate)) return false
    return true
}

/** Стражи peek-cancel по кэшу HIDE — без гейта и без текста. */
internal fun shouldPeekCancelCachedHide(
    cached: CachedHideDecision?,
    isCallOrAlarm: Boolean,
    isUnhideable: Boolean,
): Boolean = !isUnhideable && !isCallOrAlarm && cached == CachedHideDecision.HIDE

/** Что сделать со шторкой по кэшу, до модели. */
enum class ShadePeek { NONE, CANCEL, SNOOZE }

internal fun shadePeekFromCache(
    cached: CachedHideDecision?,
    isCallOrAlarm: Boolean,
    isUnhideable: Boolean,
): ShadePeek {
    if (isUnhideable || isCallOrAlarm) return ShadePeek.NONE
    return when (cached) {
        CachedHideDecision.HIDE -> ShadePeek.CANCEL
        CachedHideDecision.SNOOZE -> ShadePeek.SNOOZE
        CachedHideDecision.SHOW, null -> ShadePeek.NONE
    }
}

/**
 * Ранний hide по важности чужого канала (Ranking), без текста.
 * Не трогаем call/SMS/critical и белый список (в т.ч. text-pattern candidate).
 */
internal fun shouldPeekHideByChannelImportance(
    channelImportance: Int?,
    isCallOrAlarm: Boolean,
    isUnhideable: Boolean,
    isSmsPackage: Boolean,
    isCriticalOrEmergency: Boolean,
    hasUnconditionalWhitelist: Boolean,
    hasTextPatternWhitelistCandidate: Boolean,
): Boolean {
    if (channelImportance == null) return false
    if (isUnhideable || isCallOrAlarm || isSmsPackage || isCriticalOrEmergency) return false
    if (hasUnconditionalWhitelist || hasTextPatternWhitelistCandidate) return false
    return channelImportance == NotificationManager.IMPORTANCE_LOW ||
        channelImportance == NotificationManager.IMPORTANCE_MIN
}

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
        if (!hints.isSmsPackage) {
            hideDecisionCache.put(packageName, channelId, CachedHideDecision.HIDE)
        }
        return NotificationHideFastPath.Outcome.Hide(cacheable = !hints.isSmsPackage)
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
        if (!hints.isSmsPackage) {
            hideDecisionCache.put(packageName, channelId, CachedHideDecision.HIDE)
        }
        return NotificationHideFastPath.Outcome.Hide(cacheable = !hints.isSmsPackage)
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
