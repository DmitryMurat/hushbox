package com.hushbox.app.notification

import com.hushbox.app.data.local.ContentAffinityEntity
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.TemplateNotificationRow
import com.hushbox.app.data.local.AffinityDecay

/** Сидирование [ContentAffinityEntity] из истории карточек с тем же отпечатком текста — см.
 *  [ContentTemplatePromoter]. */
internal object ContentAffinitySeed {

    /** Как [ClassifierFeedbackUseCase] — слабый implicit-сигнал прочтения внутри приложения. */
    private const val READ_WHILE_FILTERED_MAGNITUDE = 0.3

    data class Signal(
        val timestamp: Long,
        val isOpen: Boolean,
        val magnitude: Double,
    )

    /** Собирает хронологический список сигналов для backfill. [excludeNotificationId] — текущая
     *  карточка, чей инкремент будет применён отдельно после сидирования. */
    fun buildSignals(
        notifications: List<TemplateNotificationRow>,
        events: List<NotificationEventEntity>,
        excludeNotificationId: Long?,
    ): List<Signal> {
        val eventsByNotificationId = events.groupBy { it.notificationId }
        val signals = mutableListOf<Signal>()
        for (row in notifications) {
            val rowEvents = eventsByNotificationId[row.notificationId].orEmpty()
            if (rowEvents.isNotEmpty()) {
                if (row.notificationId == excludeNotificationId) {
                    // Текущее событие (MARKED_IMPORTANT / OPEN / DISMISS) запишется после seed.
                    continue
                }
                rowEvents.forEach { signals += it.toSignal() }
            } else if (row.notificationId != excludeNotificationId) {
                inferImplicitSignal(row)?.let { signals += it }
            }
        }
        return signals.sortedBy { it.timestamp }
    }

    /** Складывает сигналы с тем же decay, что [com.hushbox.app.data.local.ContentAffinityDao]. */
    fun foldSignals(
        packageName: String,
        channelId: String,
        templateId: String,
        preview: String,
        signals: List<Signal>,
    ): ContentAffinityEntity? {
        if (signals.isEmpty()) return null
        var opens = 0.0
        var dismissals = 0.0
        var updatedAt = 0L
        for (signal in signals) {
            val factor = if (updatedAt == 0L) 1.0 else AffinityDecay.factor(updatedAt, signal.timestamp)
            opens *= factor
            dismissals *= factor
            if (signal.isOpen) {
                opens += signal.magnitude
            } else {
                dismissals += signal.magnitude
            }
            updatedAt = signal.timestamp
        }
        val total = opens + dismissals
        return ContentAffinityEntity(
            packageName = packageName,
            channelId = channelId,
            templateId = templateId,
            preview = preview,
            opens = opens,
            dismissals = dismissals,
            score = if (total > 0.0) opens / total else 0.5,
            updatedAt = updatedAt,
        )
    }

    private fun NotificationEventEntity.toSignal(): Signal {
        val (isOpen, magnitude) = when (eventType) {
            NotificationEventType.OPENED,
            NotificationEventType.MARKED_IMPORTANT,
            -> true to 1.0
            NotificationEventType.DISMISSED,
            NotificationEventType.MARKED_NORMAL,
            -> false to 1.0
            NotificationEventType.READ_IMPORTANT -> true to READ_WHILE_FILTERED_MAGNITUDE
            NotificationEventType.READ_HIDDEN -> false to READ_WHILE_FILTERED_MAGNITUDE
            else -> error("Unexpected training event $eventType")
        }
        return Signal(timestamp = timestamp, isOpen = isOpen, magnitude = magnitude)
    }

    /** Автоскрытое LOW без явных событий пользователя — implicit dismiss на момент постановки. */
    private fun inferImplicitSignal(row: TemplateNotificationRow): Signal? {
        val effectivePriority = row.correctedPriority ?: row.classifiedPriority ?: return null
        return when (effectivePriority) {
            Priority.IMPORTANT, Priority.CRITICAL -> Signal(row.postedAt, isOpen = true, magnitude = 1.0)
            Priority.LOW -> Signal(row.postedAt, isOpen = false, magnitude = 1.0)
            Priority.SYSTEM -> null
        }
    }
}
