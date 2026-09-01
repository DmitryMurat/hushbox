package com.hushbox.app.notification

/**
 * Байесовское сглаживание affinity (opens/dismissals пары приложение+канал, см. [AppAffinityEntity])
 * и производный от него confidence — насколько накопленная статистика уже достаточна, чтобы
 * доверять реальному поведению пользователя больше, чем декларируемым сигналам (важность канала,
 * категория приложения). Оба используются в [NotificationFeatureVector.from].
 */
object AffinitySmoothing {

    // Симметричный Beta-прайор: при 0 событий даёт нейтральные 0.5 — то же поведение, что раньше
    // было захардкожено как дефолт affinityNorm.
    private const val PRIOR_ALPHA = 1.0
    private const val PRIOR_BETA = 1.0

    // Сколько накопленных событий (opens+dismissals) нужно, чтобы confidence дошёл примерно до 0.5.
    private const val CONFIDENCE_HALF_LIFE_EVENTS = 6.0

    /** Half-life для шаблонного слоя — повтор промо-текста должен «отлипнуть» быстрее канала. */
    const val TEMPLATE_CONFIDENCE_HALF_LIFE_EVENTS = 3.0

    /** Сглаженная доля "открыто" среди opens+dismissals — устойчива к шуму на 1-2 первых событиях. */
    fun smoothedScore(opens: Double, dismissals: Double): Double =
        (opens + PRIOR_ALPHA) / (opens + dismissals + PRIOR_ALPHA + PRIOR_BETA)

    /** 0 при отсутствии данных (декларируемым сигналам — важности канала, категории приложения —
     *  доверяем полностью), плавно растёт к 1 по мере накопления реальных open/dismiss для этой
     *  пары приложение+канал. Используется в [NotificationFeatureVector.from], чтобы декларации
     *  (которые приложение может выставить произвольно) постепенно уступали место тому, что
     *  пользователь реально делает с уведомлениями. */
    fun confidence(
        opens: Double,
        dismissals: Double,
        halfLifeEvents: Double = CONFIDENCE_HALF_LIFE_EVENTS,
    ): Double {
        val total = opens + dismissals
        return total / (total + halfLifeEvents)
    }

    /**
     * Насколько open/dismiss внутри канала противоречат друг другу: 1 при равном числе, 0 когда
     * все события одного знака. Считается по сырым счётчикам, не по Beta-постериору — иначе даже
     * 100 открытий без смахиваний не давали бы disagreement=0 из-за прайора. Смешанный канал
     * не должен получать полный [confidence]: иначе NPS-свайпы утаскивают в Hidden и оплаты
     * из того же канала.
     */
    fun disagreement(opens: Double, dismissals: Double): Double {
        val total = opens + dismissals
        if (total == 0.0) return 1.0
        return 1.0 - kotlin.math.abs(opens - dismissals) / total
    }

    fun effectiveChannelConfidence(opens: Double, dismissals: Double): Double =
        confidence(opens, dismissals) * (1.0 - disagreement(opens, dismissals))
}
