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
    indices = [Index(value = ["notificationId"])],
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
)
