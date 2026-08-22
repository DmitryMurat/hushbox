package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class NotificationEventType {
    POSTED,
    REMOVED,
    OPENED,
    DISMISSED,
    APP_MUTED,
    MARKED_IMPORTANT,
    MARKED_NORMAL,
    CORRECTION_REVERTED,
    /** Прочитано внутри приложения, лёжа в "Скрытых" (LOW), без переноса в Важные — слабый implicit-сигнал,
     *  см. [com.hushbox.app.data.repository.NotificationRepositoryImpl.markReadWithFeedback]. */
    READ_HIDDEN,
    /** Прочитано внутри приложения, лёжа в "Важных" (IMPORTANT) — симметричный [READ_HIDDEN] positive-сигнал. */
    READ_IMPORTANT,
}

/**
 * Append-only лог implicit-сигналов реакции пользователя — источник данных
 * для онлайн-персонализации в Фазе 3. Не мутируется, только добавляется.
 */
@Entity(
    tableName = "notification_events",
    // Составной индекс, а не отдельный по notificationId: notificationId — его строгий префикс
    // (покрывает и FK, и observeFor), а reasonCode+timestamp дополнительно ускоряют коррелированный
    // MAX(timestamp)-подзапрос в NotificationEventDao.observeLastReasonByNotificationId, который
    // иначе full-scan'ит эту таблицу при каждом обновлении (append-only лог, растёт неограниченно).
    indices = [
        Index(value = ["notificationId", "reasonCode", "timestamp"]),
        Index(value = ["ruleId", "timestamp"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = NotificationEntity::class,
            parentColumns = ["id"],
            childColumns = ["notificationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class NotificationEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val notificationId: Long,
    val eventType: NotificationEventType,
    val timestamp: Long,
    /** Сырой NotificationListenerService.REASON_* для событий удаления; null для POSTED/MARKED_*. */
    val reasonCode: Int? = null,
    /** id сработавшего [AppRuleEntity] (whitelist или blacklist), если уведомление подпало под
     *  правило при ингестии — см. [com.hushbox.app.notification.NotificationIngestionUseCase.ingest].
     *  Null, если ни одно правило не совпало, или для событий, не связанных с ингестией. */
    val ruleId: Long? = null,
)
