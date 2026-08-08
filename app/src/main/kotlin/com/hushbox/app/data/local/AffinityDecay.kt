package com.hushbox.app.data.local

import kotlin.math.pow

/**
 * Экспоненциальное затухание накопленных `opens`/`dismissals` в [AppAffinityEntity] со временем —
 * применяется только в момент нового события по той же паре пакет+канал ([AppAffinityDao]), без
 * фонового воркера: если по паре давно нет новых событий, её `score` просто замирает на последнем
 * значении (осознанное ограничение, а не забытый случай).
 *
 * Период полураспада — 30 дней: старое поведение пользователя теряет половину веса за месяц
 * молчания по этой же паре, прежде чем накопить эффект от нового события.
 */
object AffinityDecay {

    private const val HALF_LIFE_DAYS = 30.0
    private const val MILLIS_PER_DAY = 24 * 60 * 60 * 1000L

    /** Множитель для `opens`/`dismissals`, накопленных на момент [previousUpdatedAt], применяемый перед
     *  учётом нового события в момент [timestamp]. `timestamp` до [previousUpdatedAt] (рассинхронизация
     *  часов) не даёт множитель > 1 — трактуется как отсутствие прошедшего времени. */
    fun factor(previousUpdatedAt: Long, timestamp: Long): Double {
        val elapsedDays = (timestamp - previousUpdatedAt).coerceAtLeast(0L) / MILLIS_PER_DAY.toDouble()
        return 0.5.pow(elapsedDays / HALF_LIFE_DAYS)
    }
}
