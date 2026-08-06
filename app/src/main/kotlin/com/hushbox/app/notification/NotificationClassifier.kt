package com.hushbox.app.notification

import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationFeatureEntity

/**
 * `correctedPriority` — ручная коррекция классификации для конкретного оповещения (см.
 * `NotificationEntity.correctedPriority`), проверяется первой и перекрывает всё остальное:
 * это самое явное и самое недавнее намерение пользователя. Помимо оверрайда вывода для этого
 * оповещения, коррекция также подмешивается SGD-шагом в весах ([NotificationRepository.correctPriority]),
 * так что похожие будущие оповещения классифицируются иначе без ручного вмешательства.
 *
 * `pinnedPriority` — ручной оверрайд пользователя по пакету (см. `AppSettingsEntity`), проверяется
 * следующим и перекрывает даже `hasSensitiveKeyword`. Не влияет на affinity/веса — SGD в
 * `NotificationRepository.recordEventForKey` продолжает обучаться на реальных open/dismiss как обычно.
 *
 * `hasSensitiveKeyword` / [CriticalPackages] — жёсткие оверрайды в CRITICAL **вне обучаемой
 * модели**: коды подтверждения и события календаря/будильника не должны пропадать из-за
 * персонализации, даже если пользователь массово смахивает уведомления этого приложения. Иначе —
 * [OnlineLogisticRegression.predict]
 * по текущим весам, порог 0.5 → IMPORTANT/LOW. Дефолтные веса ([ClassifierWeightsEntity.DEFAULT])
 * подобраны так, чтобы это приближённо соответствовало rule-based классификатору Фазы 2 (это
 * линейное приближение, не точная копия ветвлений — например, очень низкая важность канала
 * теперь может быть перекрыта важной категорией, чего не было в чисто ветвящихся правилах).
 */
object NotificationClassifier {

    fun classify(
        features: NotificationFeatureEntity,
        weights: ClassifierWeightsEntity,
        affinityScore: Double?,
        pinnedPriority: Priority? = null,
        dismissals: Int = 0,
        correctedPriority: Priority? = null,
        packageName: String? = null,
    ): Priority {
        if (correctedPriority != null) return correctedPriority
        if (pinnedPriority != null) return pinnedPriority
        if (features.hasSensitiveKeyword) return Priority.CRITICAL
        if (CriticalPackages.contains(packageName)) return Priority.CRITICAL

        val vector = NotificationFeatureVector.from(features, affinityScore, dismissals)
        val score = OnlineLogisticRegression.predict(vector, weights)
        return if (score >= 0.5) Priority.IMPORTANT else Priority.LOW
    }
}
