package com.hushbox.app.notification

/**
 * Когда шаблон стоит хранить в `content_affinity`: не жанр («это чат / это промо»), а повтор
 * отпечатка у той же пары пакет+канал. Высокоэнтропийный канал (почти все тексты уникальны)
 * выключает шаблонный слой — остаёмся на канале.
 */
object ContentTemplatePolicy {
    /** Минимум уведомлений в канале, после которого можно судить об энтропии. */
    const val ENTROPY_MIN_NOTIFICATIONS = 20

    /**
     * Доля повторов (`1 - distinct/total`), ниже которой канал считается высокоэнтропийным.
     * 0.15 ≈ uniqueRatio > 0.85: Telegram/новости, а не три крутящихся промо-текста.
     */
    const val REPEAT_RATIO_THRESHOLD = 0.15

    fun isHighEntropy(total: Int, distinctTemplates: Int): Boolean {
        if (total < ENTROPY_MIN_NOTIFICATIONS) return false
        val uniqueRatio = distinctTemplates.toDouble() / total.coerceAtLeast(1)
        return uniqueRatio > (1.0 - REPEAT_RATIO_THRESHOLD)
    }

    /**
     * [alreadyPromoted] — строка `content_affinity` уже есть.
     * [notificationsWithThisTemplate] — сколько карточек с этим `templateId` сейчас в истории
     * (включая текущую).
     */
    fun shouldTrackTemplate(
        alreadyPromoted: Boolean,
        notificationsWithThisTemplate: Int,
        totalInChannel: Int,
        distinctTemplates: Int,
    ): Boolean {
        if (alreadyPromoted) return true
        if (isHighEntropy(totalInChannel, distinctTemplates)) return false
        return notificationsWithThisTemplate >= 2
    }
}
