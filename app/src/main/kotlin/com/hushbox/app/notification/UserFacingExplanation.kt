package com.hushbox.app.notification

import com.hushbox.app.data.local.NotificationFeatureEntity

/**
 * Человекочитаемое объяснение классификации для основного UI (не debug-строки
 * [Explainability.topReasons]). Считается в [NotificationEnricher] по тем же оверрайдам,
 * что и [NotificationClassifier.classifyFromScore], без пересчёта скора.
 */
enum class ExplanationReason {
    /** Cell Broadcast / WEA. */
    EMERGENCY,
    /** OTP / код подтверждения по ключевым словам. */
    SENSITIVE_KEYWORD,
    /** Notification.category CALL/ALARM. */
    CALL_OR_ALARM,
    /** Пакет из seed-списка критичных (банк, SMS, аутентификатор…). */
    CRITICAL_PACKAGE,
    /** Android подменил текст (Ranking.hasSensitiveContent) — держим в Важных, любой пакет. */
    SYSTEM_REDACTED_SMS,
    /** Белый список. */
    RULE_IMPORTANT,
    /** Чёрный список. */
    RULE_LOW,
    /** Ручная правка приоритета этого уведомления. */
    MANUAL_CORRECTION,
    /** Модель/привычки → важное. */
    LEARNING_IMPORTANT,
    /** Модель/привычки → скрытое. */
    LEARNING_HIDDEN,
    /** Уточнение: часто открываете уведомления этого приложения/канала. */
    OFTEN_OPENS,
    /** Уточнение: обычно смахиваете такие уведомления. */
    OFTEN_DISMISSES,
    /** Мало open/dismiss — сортировка ещё настраивается. */
    INSUFFICIENT_DATA,
    /** Нет сохранённых features. */
    UNKNOWN,
}

/**
 * @param primary главная причина (одна)
 * @param secondary уточнение по привычкам, если есть (часто открываете / смахиваете)
 */
data class UserFacingExplanation(
    val primary: ExplanationReason,
    val secondary: ExplanationReason? = null,
) {
    /** Жёсткая защита, а не обучение — для блока «это защита, не догадка». */
    val isProtection: Boolean
        get() = primary == ExplanationReason.EMERGENCY ||
            primary == ExplanationReason.SENSITIVE_KEYWORD ||
            primary == ExplanationReason.CALL_OR_ALARM ||
            primary == ExplanationReason.CRITICAL_PACKAGE ||
            primary == ExplanationReason.SYSTEM_REDACTED_SMS
}

/**
 * Порядок совпадает с [NotificationClassifier.classifyFromScore]: emergency → ручная
 * правка → правило → sensitive → call/alarm → critical package → обучение/дефолт.
 */
object UserFacingExplanationResolver {

    /** Ниже этого confidence (half-life = 6) считаем, что данных ещё мало. */
    private const val INSUFFICIENT_CONFIDENCE = 0.3

    private const val OFTEN_OPENS_THRESHOLD = 0.65
    private const val OFTEN_DISMISSES_THRESHOLD = 0.35

    fun resolve(
        priority: Priority,
        correctedPriority: Priority?,
        rulePriority: Priority?,
        isEmergencyPackage: Boolean,
        isCriticalPackage: Boolean,
        features: NotificationFeatureEntity?,
        opens: Double,
        dismissals: Double,
    ): UserFacingExplanation? {
        if (priority == Priority.SYSTEM) return null

        if (isEmergencyPackage) {
            return UserFacingExplanation(ExplanationReason.EMERGENCY)
        }
        if (correctedPriority != null) {
            return UserFacingExplanation(ExplanationReason.MANUAL_CORRECTION)
        }
        if (features?.systemRedactedSensitive == true) {
            if (features.hasSensitiveKeyword) {
                return UserFacingExplanation(ExplanationReason.SENSITIVE_KEYWORD)
            }
            if (features.isCallOrAlarmCategory) {
                return UserFacingExplanation(ExplanationReason.CALL_OR_ALARM)
            }
            if (isCriticalPackage) {
                return UserFacingExplanation(ExplanationReason.CRITICAL_PACKAGE)
            }
            return UserFacingExplanation(ExplanationReason.SYSTEM_REDACTED_SMS)
        }
        when (rulePriority) {
            Priority.IMPORTANT -> return UserFacingExplanation(ExplanationReason.RULE_IMPORTANT)
            Priority.LOW -> return UserFacingExplanation(ExplanationReason.RULE_LOW)
            else -> Unit
        }
        if (features == null) {
            return UserFacingExplanation(ExplanationReason.UNKNOWN)
        }
        if (features.hasSensitiveKeyword) {
            return UserFacingExplanation(ExplanationReason.SENSITIVE_KEYWORD)
        }
        if (features.isCallOrAlarmCategory) {
            return UserFacingExplanation(ExplanationReason.CALL_OR_ALARM)
        }
        if (isCriticalPackage) {
            return UserFacingExplanation(ExplanationReason.CRITICAL_PACKAGE)
        }

        val confidence = AffinitySmoothing.confidence(opens, dismissals)
        if (confidence < INSUFFICIENT_CONFIDENCE) {
            return UserFacingExplanation(ExplanationReason.INSUFFICIENT_DATA)
        }

        val smoothed = AffinitySmoothing.smoothedScore(opens, dismissals)
        val habit: ExplanationReason? = when {
            smoothed >= OFTEN_OPENS_THRESHOLD -> ExplanationReason.OFTEN_OPENS
            smoothed <= OFTEN_DISMISSES_THRESHOLD -> ExplanationReason.OFTEN_DISMISSES
            else -> null
        }

        val primary = when (priority) {
            Priority.IMPORTANT -> ExplanationReason.LEARNING_IMPORTANT
            Priority.LOW -> ExplanationReason.LEARNING_HIDDEN
            // CRITICAL без оверрайдов на практике не бывает; запасной текст.
            Priority.CRITICAL -> ExplanationReason.CRITICAL_PACKAGE
            Priority.SYSTEM -> return null
        }
        return UserFacingExplanation(primary, secondary = habit)
    }
}
