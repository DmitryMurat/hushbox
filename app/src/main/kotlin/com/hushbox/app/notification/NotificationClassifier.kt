package com.hushbox.app.notification

import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationFeatureEntity

data class PostedNotificationDecision(val priority: Priority, val score: Double, val shouldHide: Boolean)

/**
 * `correctedPriority` — ручная коррекция классификации для конкретного оповещения (см.
 * `NotificationEntity.correctedPriority`), проверяется первой и перекрывает всё остальное:
 * это самое явное и самое недавнее намерение пользователя. Помимо оверрайда вывода для этого
 * оповещения, коррекция также подмешивается SGD-шагом в весах ([NotificationRepository.correctPriority]),
 * так что похожие будущие оповещения классифицируются иначе без ручного вмешательства.
 *
 * `matchesRule` — включённое whitelist-правило на паре пакет+канал (см. `AppRuleEntity`, экран
 * «Правила»), проверяется следующим — раньше `pinnedPriority`, потому что оно более специфично
 * (конкретный канал, а не весь пакет). Форсирует IMPORTANT (не CRITICAL — это ручной пользовательский
 * whitelist, а не жёсткий продуктовый оверрайд вроде `hasSensitiveKeyword`/`isCriticalPackage`).
 *
 * `pinnedPriority` — ручной оверрайд пользователя по пакету (см. `AppSettingsEntity`), проверяется
 * следующим и перекрывает даже `hasSensitiveKeyword`. Не влияет на affinity/веса — SGD в
 * `NotificationRepository.recordEventForKey` продолжает обучаться на реальных open/dismiss как обычно.
 *
 * `hasSensitiveKeyword` / `isCriticalPackage` (см. [com.hushbox.app.data.local.CriticalPackageEntity])
 * — жёсткие оверрайды в CRITICAL **вне обучаемой модели**: коды подтверждения и события
 * календаря/будильника/SMS не должны пропадать из-за
 * персонализации, даже если пользователь массово смахивает уведомления этого приложения. Иначе —
 * [OnlineLogisticRegression.predict]
 * по текущим весам, порог 0.5 → IMPORTANT/LOW. Дефолтные веса ([ClassifierWeightsEntity.DEFAULT])
 * подобраны так, чтобы это приближённо соответствовало rule-based классификатору Фазы 2 (это
 * линейное приближение, не точная копия ветвлений — например, очень низкая важность канала
 * теперь может быть перекрыта важной категорией, чего не было в чисто ветвящихся правилах).
 *
 * Это описание для [classify] — функции, которая единственный раз вычисляет модельный скор
 * при постановке уведомления. Для отображения уже поставленных уведомлений используется
 * [classifyFromScore], которая читает сохранённый скор вместо live-весов — см. её комментарий.
 */
object NotificationClassifier {

    /**
     * Используется только в момент постановки уведомления ([HushboxNotificationListenerService]) —
     * тогда веса берутся "живыми", потому что для этого уведомления модельный скор ещё нигде не
     * сохранён. Результат ([score]) сохраняется в [NotificationEntity.score] и дальше для
     * отображения уже не пересчитывается — см. [classifyFromScore] и его комментарий про то,
     * почему live-веса нельзя использовать повторно при каждом рендере списка.
     */
    fun classify(
        features: NotificationFeatureEntity,
        weights: ClassifierWeightsEntity,
        affinityScore: Double?,
        pinnedPriority: Priority? = null,
        dismissals: Int = 0,
        correctedPriority: Priority? = null,
        isCriticalPackage: Boolean = false,
        matchesRule: Boolean = false,
    ): Priority {
        if (correctedPriority != null) return correctedPriority
        if (matchesRule) return Priority.IMPORTANT
        if (pinnedPriority != null) return pinnedPriority
        if (features.hasSensitiveKeyword) return Priority.CRITICAL
        if (isCriticalPackage) return Priority.CRITICAL

        val score = score(features, weights, affinityScore, dismissals)
        return if (score >= 0.5) Priority.IMPORTANT else Priority.LOW
    }

    /**
     * Приоритет для отображения в списке — в отличие от [classify], не пересчитывает модельный
     * скор из текущих (живых) весов, а берёт [score], уже вычисленный и сохранённый в
     * [NotificationEntity.score] на момент постановки уведомления ([classify] выше).
     *
     * Это принципиально: веса классификатора — общий на всё приложение singleton
     * ([ClassifierWeightsEntity]), и каждая ручная коррекция ("Пометить как важное/обычное")
     * делает шаг SGD, сдвигающий его. Если бы приоритет пересчитывался заново на каждый рендер
     * списка по live-весам (как раньше), один клик по одному уведомлению мог задним числом
     * сдвинуть видимый тип у других уже показанных уведомлений — в том числе от других
     * приложений — просто потому, что их скор оказывался близко к порогу 0.5. Заморозка на
     * сохранённом скоре гарантирует, что тип уже показанного уведомления меняется только явным
     * действием пользователя: коррекцией/отменой коррекции (пишут `correctedPriority` напрямую)
     * или изменением pinned-приоритета пакета в Настройках (тоже читается динамически — это
     * осознанный оверрайд на уровне пакета, а не следствие обучения модели).
     */
    fun classifyFromScore(
        features: NotificationFeatureEntity,
        score: Double?,
        pinnedPriority: Priority? = null,
        correctedPriority: Priority? = null,
        isCriticalPackage: Boolean = false,
        matchesRule: Boolean = false,
    ): Priority {
        if (correctedPriority != null) return correctedPriority
        if (matchesRule) return Priority.IMPORTANT
        if (pinnedPriority != null) return pinnedPriority
        if (features.hasSensitiveKeyword) return Priority.CRITICAL
        if (isCriticalPackage) return Priority.CRITICAL

        // score == null — переходное состояние сразу после upsert/saveFeatures, до того как
        // decidePostedNotification успел посчитать и сохранить скор; IMPORTANT — тот же
        // безопасный дефолт, что и при полностью отсутствующих features (см. NotificationListViewModel.toListItem).
        return if ((score ?: 1.0) >= 0.5) Priority.IMPORTANT else Priority.LOW
    }

    /**
     * Вес классификатора (вероятность "важно" по [OnlineLogisticRegression]) — в отличие от
     * [classify], всегда считается по модели, независимо от жёстких оверрайдов (ручная коррекция,
     * pinned, sensitive keyword, isCriticalPackage). Используется, когда нужно именно число, а не
     * итоговый Priority — например, для отображения "веса" на экране отладки.
     */
    fun score(
        features: NotificationFeatureEntity,
        weights: ClassifierWeightsEntity,
        affinityScore: Double?,
        dismissals: Int = 0,
    ): Double {
        val vector = NotificationFeatureVector.from(features, affinityScore, dismissals)
        return OnlineLogisticRegression.predict(vector, weights)
    }

    /**
     * Скрываем из системной шторки только "Общие" (LOW) — оригинал остаётся доступен в самом
     * Hushbox (вкладка "Общие"). Единственная точка входа для классификации только что
     * поставленного уведомления ([HushboxNotificationListenerService.onNotificationPosted]) —
     * объединяет [classify] (итоговый приоритет) и [score] (число, сохраняемое в
     * [NotificationEntity.score] для последующего [classifyFromScore]).
     */
    fun decidePostedNotification(
        features: NotificationFeatureEntity,
        weights: ClassifierWeightsEntity,
        affinity: AppAffinityEntity?,
        pinnedPriority: Priority?,
        isCriticalPackage: Boolean = false,
        matchesRule: Boolean = false,
    ): PostedNotificationDecision {
        val priority = classify(
            features,
            weights,
            affinity?.score,
            pinnedPriority,
            affinity?.dismissals ?: 0,
            isCriticalPackage = isCriticalPackage,
            matchesRule = matchesRule,
        )
        val score = score(features, weights, affinity?.score, affinity?.dismissals ?: 0)
        return PostedNotificationDecision(priority, score, shouldHide = priority == Priority.LOW)
    }
}
