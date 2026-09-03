package com.hushbox.app.notification

import com.hushbox.app.data.local.NotificationEventType
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Мост между ранним `cancelNotification` (до upsert строки) и [HushboxNotificationListenerService.onNotificationRemoved].
 *
 * Пока key в [pendingKeys], REMOVED от `REASON_LISTENER_CANCEL` может прийти раньше, чем строка
 * появится в БД — тогда [deferRemoval] откладывает событие, а [takeDeferredRemoval] отдаёт его
 * вызывающей стороне сразу после успешного upsert.
 */
@Singleton
class PendingListenerCancelStore @Inject constructor() {

    data class DeferredRemoval(
        val eventType: NotificationEventType,
        val timestamp: Long,
        val reasonCode: Int?,
    )

    private val pendingKeys = ConcurrentHashMap.newKeySet<String>()
    private val deferredRemovals = ConcurrentHashMap<String, DeferredRemoval>()

    fun markPending(notificationKey: String) {
        pendingKeys.add(notificationKey)
    }

    fun clearPending(notificationKey: String) {
        pendingKeys.remove(notificationKey)
    }

    fun isPending(notificationKey: String): Boolean = pendingKeys.contains(notificationKey)

    /**
     * Если hide ещё не закоммитил строку — запоминаем removal и возвращаем `true`
     * (вызывающая сторона не должна звать recordEventForKey сейчас).
     */
    fun deferRemovalIfPending(
        notificationKey: String,
        eventType: NotificationEventType,
        timestamp: Long,
        reasonCode: Int?,
    ): Boolean {
        if (!pendingKeys.contains(notificationKey)) return false
        deferredRemovals[notificationKey] = DeferredRemoval(eventType, timestamp, reasonCode)
        return true
    }

    fun takeDeferredRemoval(notificationKey: String): DeferredRemoval? =
        deferredRemovals.remove(notificationKey)
}
