package com.hushbox.app.notification

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.di.NotificationServiceEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class HushboxNotificationListenerService : NotificationListenerService() {

    private lateinit var repository: NotificationRepository
    private lateinit var applicationScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        val entryPoint = NotificationServiceEntryPoint.resolve(applicationContext)
        repository = entryPoint.notificationRepository()
        applicationScope = entryPoint.applicationScope()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val entity = NotificationEntity(
            notificationKey = sbn.key,
            packageName = sbn.packageName,
            title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString(),
            text = extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString(),
            postedAt = sbn.postTime,
        )
        applicationScope.launch {
            val id = repository.upsert(entity)
            repository.recordEvent(
                NotificationEventEntity(
                    notificationId = id,
                    eventType = NotificationEventType.POSTED,
                    timestamp = sbn.postTime,
                ),
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // Обработка удаления/прочтения — часть P2, здесь пока не реализована.
    }
}
