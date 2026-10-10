package com.hushbox.app.notification

import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.ContentAffinityEntity
import com.hushbox.app.data.local.NotificationFeatureEntity

data class PostedNotificationDecision(val priority: Priority, val score: Double, val shouldHide: Boolean)

/**
 * `isEmergencyPackage` (см. [com.hushbox.app.notification.CriticalAppType.EMERGENCY]) — системный
 * приёмник Cell Broadcast/WEA (штормовые/эвакуационные оповещения оператора). Проверяется САМОЙ
 * первой, даже раньше `correctedPriority` — это единственный оверрайд во всём классификаторе с таким
 * приоритетом. Обоснование: WEA — сигнал о непосредственной угрозе жизни, у которого не может быть
 * "ложного" ручного понижения задним числом (правило/коррекция, заведённые пользователем по этому
 * пакету/каналу когда-то раньше по другой причине, не должны тихо погасить оповещение об эвакуации).
 * См. также [HushboxNotificationListenerService.onNotificationPosted], где `isEmergencyPackage`
 * дополнительно исключает уведомление из ветки SYSTEM/`isUnhideable`, чтобы оно вообще доходило до
 * классификатора, а не пропускалось как обычный ongoing-статус системного пакета.
 *
 * `correctedPriority` — ручная коррекция классификации для конкретного оповещения (см.
 * `NotificationEntity.correctedPriority`), проверяется следующей и перекрывает всё остальное кроме
 * emergency: это самое явное и самое недавнее намерение пользователя. Помимо оверрайда вывода для этого
 * оповещения, коррекция также подмешивается SGD-шагом в весах ([NotificationRepository.correctPriority]),
 * так что похожие будущие оповещения классифицируются иначе без ручного вмешательства.
 *
 * `rulePriority` — приоритет из правила пользователя по пакету(+каналу) (см. `AppRuleEntity` с
 * `kind == WHITELIST`, экран «Правила»), проверяется следующим. Только `IMPORTANT`/`LOW` — сюда никогда не передают
 * `CRITICAL` (это ручной пользовательский оверрайд, а не жёсткий продуктовый вроде
 * `hasSensitiveKeyword`/`isCriticalPackage`) и не `null`, если правило вообще не совпало. Разрешение
 * «канал специфичнее, чем весь пакет» и гейтинг `IMPORTANT`-правил тумблером `processRuleNotifications`
 * (`LOW` никогда не гейтится) происходит до вызова этой функции — см.
 * [com.hushbox.app.data.repository.gateRulePriority] и вызывающий код.
 *
 * `isBlacklisted` — включённое правило чёрного списка по пакету(+каналу), опционально сузенное
 * текстовым условием (см. `AppRuleEntity` с `kind == BLACKLIST`, экран «Правила»), проверяется следующим и
 * форсирует `LOW` — то есть перебивает `hasSensitiveKeyword`/`isCallOrAlarmCategory`/`isCriticalPackage`
 * (пользователь может осознанно скрыть даже критичный источник, например коды от неиспользуемого
 * банка), но не `isEmergencyPackage` — экстренные оповещения (WEA/Cell Broadcast) не перебиваются
 * никаким пользовательским правилом ни при каких условиях.
 *
 * `hasSensitiveKeyword` / `isCallOrAlarmCategory` / `isCriticalPackage` (см.
 * [com.hushbox.app.data.local.CriticalPackageEntity]) — жёсткие оверрайды в CRITICAL **вне обучаемой
 * модели**: коды подтверждения, звонки/будильники (по `Notification.category`, независимо от пакета)
 * события календаря/SMS/аутентификаторов из seed-списка не должны пропадать из-за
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
     * Порог модельного скора: `score >= LOW_SCORE_THRESHOLD` → IMPORTANT, иначе LOW (см. [classify] /
     * [classifyFromScore]). SQL-агрегат «Скрытые за день» читает
     * [com.hushbox.app.data.local.NotificationEntity.classifiedPriority], а не этот порог.
     */
    const val LOW_SCORE_THRESHOLD = 0.5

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
        opens: Double = 0.0,
        rulePriority: Priority? = null,
        dismissals: Double = 0.0,
        correctedPriority: Priority? = null,
        isCriticalPackage: Boolean = false,
        isEmergencyPackage: Boolean = false,
        isBlacklisted: Boolean = false,
        pairWeights: ClassifierWeightsPairEntity? = null,
        templateOpens: Double = 0.0,
        templateDismissals: Double = 0.0,
    ): Priority {
        if (isEmergencyPackage) return Priority.CRITICAL
        if (correctedPriority != null) return correctedPriority
        systemRedactedSmsPriority(features, isCriticalPackage)?.let { return it }
        if (rulePriority != null) return rulePriority
        if (isBlacklisted) return Priority.LOW
        if (features.hasSensitiveKeyword) return Priority.CRITICAL
        if (features.isCallOrAlarmCategory) return Priority.CRITICAL
        if (isCriticalPackage) return Priority.CRITICAL

        val score = score(features, weights, opens, dismissals, pairWeights, templateOpens, templateDismissals)
        return if (score >= LOW_SCORE_THRESHOLD) Priority.IMPORTANT else Priority.LOW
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
        rulePriority: Priority? = null,
        correctedPriority: Priority? = null,
        isCriticalPackage: Boolean = false,
        isEmergencyPackage: Boolean = false,
    ): Priority {
        if (isEmergencyPackage) return Priority.CRITICAL
        if (correctedPriority != null) return correctedPriority
        systemRedactedSmsPriority(features, isCriticalPackage)?.let { return it }
        if (rulePriority != null) return rulePriority
        if (features.hasSensitiveKeyword) return Priority.CRITICAL
        if (features.isCallOrAlarmCategory) return Priority.CRITICAL
        if (isCriticalPackage) return Priority.CRITICAL

        // score == null — переходное состояние сразу после upsert/saveFeatures, до того как
        // decidePostedNotification успел посчитать и сохранить скор; IMPORTANT — тот же
        // безопасный дефолт, что и при полностью отсутствующих features (см. NotificationFeedViewModel.toListItem).
        return if ((score ?: 1.0) >= LOW_SCORE_THRESHOLD) Priority.IMPORTANT else Priority.LOW
    }

    /**
     * Вес классификатора (вероятность "важно") — в отличие от [classify], всегда считается по
     * модели, независимо от жёстких оверрайдов (ручная коррекция, pinned, sensitive keyword,
     * isCriticalPackage). Используется, когда нужно именно число, а не итоговый Priority —
     * например, для отображения "веса" на экране отладки.
     *
     * Это блендинг трёх источников, а не чистый выход [OnlineLogisticRegression]:
     * постериор шаблона (если есть статистика по отпечатку текста), демпфированный постериор
     * канала ([AffinitySmoothing.effectiveChannelConfidence] — смешанный канал не получает
     * полный confidence) и `modelScore` (глобальная + pair-модель).
     *
     * Сама "модель" здесь тоже блендинг двух весов, если передан [pairWeights]: общей singleton-
     * модели ([weights]) и персонализированной под конкретную пару пакет+канал
     * ([ClassifierWeightsPairEntity]). Вес блендинга — `pairWeights.updateCount / N`, где N —
     * порог "надёжности" пары ([PAIR_CONFIDENCE_UPDATE_COUNT_THRESHOLD]): при `pairWeights == null`
     * или `updateCount == 0` (связка встретилась впервые) это строго общая модель — новые связки
     * приложение+канал классифицируются точно так же, как и до появления персонализации, а не
     * скрываются агрессивнее из-за отсутствия истории. По мере накопления `updateCount`
     * предсказание всё сильнее опирается на веса, обученные именно на этой связке.
     */
    fun score(
        features: NotificationFeatureEntity,
        weights: ClassifierWeightsEntity,
        opens: Double = 0.0,
        dismissals: Double = 0.0,
        pairWeights: ClassifierWeightsPairEntity? = null,
        templateOpens: Double = 0.0,
        templateDismissals: Double = 0.0,
    ): Double {
        val vector = NotificationFeatureVector.from(features, opens, dismissals)
        val globalModelScore = OnlineLogisticRegression.predict(vector, weights)
        val modelScore = if (pairWeights != null && pairWeights.updateCount > 0) {
            val pairConfidence = (pairWeights.updateCount.toDouble() / PAIR_CONFIDENCE_UPDATE_COUNT_THRESHOLD).coerceIn(0.0, 1.0)
            val pairModelScore = OnlineLogisticRegression.predict(vector, pairWeights.toWeights())
            pairModelScore * pairConfidence + globalModelScore * (1 - pairConfidence)
        } else {
            globalModelScore
        }
        val templateConf = AffinitySmoothing.confidence(
            templateOpens,
            templateDismissals,
            AffinitySmoothing.TEMPLATE_CONFIDENCE_HALF_LIFE_EVENTS,
        )
        val templatePosterior = AffinitySmoothing.smoothedScore(templateOpens, templateDismissals)
        val channelConfEff = AffinitySmoothing.effectiveChannelConfidence(opens, dismissals)
        val posteriorScore = AffinitySmoothing.smoothedScore(opens, dismissals)
        return templatePosterior * templateConf +
            posteriorScore * channelConfEff * (1 - templateConf) +
            modelScore * (1 - templateConf) * (1 - channelConfEff)
    }

    /**
     * Скрываем из системной шторки только "Скрытые" (LOW) — оригинал остаётся доступен в самом
     * Hushbox (вкладка "Скрытые"). Единственная точка входа для классификации только что
     * поставленного уведомления ([HushboxNotificationListenerService.onNotificationPosted]) —
     * объединяет [classify] (итоговый приоритет) и [score] (число, сохраняемое в
     * [NotificationEntity.score] для последующего [classifyFromScore]).
     */
    fun decidePostedNotification(
        features: NotificationFeatureEntity,
        weights: ClassifierWeightsEntity,
        affinity: AppAffinityEntity?,
        rulePriority: Priority?,
        isCriticalPackage: Boolean = false,
        isEmergencyPackage: Boolean = false,
        isBlacklisted: Boolean = false,
        pairWeights: ClassifierWeightsPairEntity? = null,
        contentAffinity: ContentAffinityEntity? = null,
        /** Soft SMS: opens/dismissals отправителя вместо channel app_affinity. */
        senderOpens: Double? = null,
        senderDismissals: Double? = null,
    ): PostedNotificationDecision {
        val templateOpens = contentAffinity?.opens ?: 0.0
        val templateDismissals = contentAffinity?.dismissals ?: 0.0
        // При soft SMS слой «канал» в бленде — статистика отправителя; иначе app_affinity.
        val opens = senderOpens ?: (affinity?.opens ?: 0.0)
        val dismissals = senderDismissals ?: (affinity?.dismissals ?: 0.0)
        // Pair-модель завязана на канал Messages целиком — при soft SMS не подмешиваем.
        val effectivePairWeights = if (senderOpens != null) null else pairWeights
        val priority = classify(
            features,
            weights,
            opens,
            rulePriority,
            dismissals,
            isCriticalPackage = isCriticalPackage,
            isEmergencyPackage = isEmergencyPackage,
            isBlacklisted = isBlacklisted,
            pairWeights = effectivePairWeights,
            templateOpens = templateOpens,
            templateDismissals = templateDismissals,
        )
        val score = score(
            features,
            weights,
            opens,
            dismissals,
            effectivePairWeights,
            templateOpens,
            templateDismissals,
        )
        return PostedNotificationDecision(priority, score, shouldHide = priority == Priority.LOW)
    }

    /**
     * Уведомление любого пакета, у которого система подменила текст (Ranking.hasSensitiveContent).
     * Оригинал остаётся только в шторке, поэтому пол — IMPORTANT, а критичный пакет /
     * OTP-ключевые слова / звонок не понижаем до Important. Чёрный список и модельный LOW этот
     * пол не пробивают; ручная коррекция и emergency проверяются раньше.
     */
    private fun systemRedactedSmsPriority(
        features: NotificationFeatureEntity,
        isCriticalPackage: Boolean,
    ): Priority? {
        if (!features.systemRedactedSensitive) return null
        if (features.hasSensitiveKeyword || features.isCallOrAlarmCategory || isCriticalPackage) {
            return Priority.CRITICAL
        }
        return Priority.IMPORTANT
    }

    /** Порог `updateCount` парной модели, при котором блендинг в [score] полностью доверяет ей
     *  (`pairConfidence = 1.0`) — ниже он линейно растёт от 0. См. комментарий к [score].
     *  `internal`, чтобы debug-инспектор весов показывал ту же долю, что и инференс. */
    internal const val PAIR_CONFIDENCE_UPDATE_COUNT_THRESHOLD = 15
}
