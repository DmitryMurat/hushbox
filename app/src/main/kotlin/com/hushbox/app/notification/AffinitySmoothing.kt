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

    /** Сглаженная доля "открыто" среди opens+dismissals — устойчива к шуму на 1-2 первых событиях. */
    fun smoothedScore(opens: Int, dismissals: Int): Double =
        (opens + PRIOR_ALPHA) / (opens + dismissals + PRIOR_ALPHA + PRIOR_BETA)

    /** 0 при отсутствии данных (декларируемым сигналам — важности канала, категории приложения —
     *  доверяем полностью), плавно растёт к 1 по мере накопления реальных open/dismiss для этой
     *  пары приложение+канал. Используется в [NotificationFeatureVector.from], чтобы декларации
     *  (которые приложение может выставить произвольно) постепенно уступали место тому, что
     *  пользователь реально делает с уведомлениями. */
    fun confidence(opens: Int, dismissals: Int): Double {
        val total = (opens + dismissals).toDouble()
        return total / (total + CONFIDENCE_HALF_LIFE_EVENTS)
    }
}
