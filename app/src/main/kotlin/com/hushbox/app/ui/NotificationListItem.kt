package com.hushbox.app.ui

import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.UserFacingExplanation

/**
 * Уведомление, обогащённое до состояния, готового для отображения в списке (главный экран,
 * отладка, история, избранное) — приоритет/explainability, см. [com.hushbox.app.notification.NotificationEnricher].
 */
data class NotificationListItem(
    val notification: NotificationEntity,
    val priority: Priority,
    val affinityScore: Double?,
    val reasons: List<String>,
    val isPinned: Boolean,
    val appCategory: Int?,
    /** Важность канала уведомлений (NotificationManager.IMPORTANCE_*) — только для экрана отладки. */
    val channelImportance: Int?,
    /** Имя последнего NotificationListenerService.REASON_* (см. [com.hushbox.app.notification.removalReasonName]) — только для экрана отладки. */
    val removalReasonLabel: String?,
    /** Канал уведомлений приложения (Notification Channel) — только для экрана отладки. */
    val channelId: String?,
    /** Совпадает ли с включённым allowlist-правилом (см. [com.hushbox.app.data.local.AppRuleEntity]) —
     * скрывает «Перенести в важные» в меню карточки: правило уже покрывает это оповещение. */
    val matchesRule: Boolean = false,
    /** Скор по текущим (уже обучившимся с момента появления) весам классификатора — только для
     * экрана отладки, отображается рядом со скором на момент появления. */
    val currentScore: Double? = null,
    /** Насколько [currentScore] опирается на реальный Bayesian-постериор по этой паре
     * приложение+канал, а не на декларации (см. [com.hushbox.app.notification.AffinitySmoothing.confidence])
     * — только для экрана отладки. `null`, когда features неизвестны. */
    val affinityConfidence: Double? = null,
    /** Сырое значение `Notification.category` (например "call", "alarm") — только для экрана отладки. */
    val notificationCategory: String? = null,
    /** Пояснение «почему здесь» для основного UI; `null` у SYSTEM. */
    val explanation: UserFacingExplanation? = null,
    /** Android скрыл title/text от слушателя — в карточке заголовок «Скрыто системой». */
    val systemRedactedSensitive: Boolean = false,
) {
    /**
     * Текст заголовка для UI: при [systemRedactedSensitive] — [hiddenBySystem], иначе непустой
     * title или [noTitle] (в т.ч. для `""`, который иначе давал бы пустую строку в карточке).
     */
    fun resolvedTitle(hiddenBySystem: String, noTitle: String): String = when {
        systemRedactedSensitive -> hiddenBySystem
        else -> {
            val title = notification.title
            if (!title.isNullOrBlank()) title else noTitle
        }
    }
}

/** Фильтр по пакету/тексту, общий для постраничных списков (история, избранное). */
data class HistoryFilter(val packageName: String? = null, val query: String? = null)
