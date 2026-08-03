package com.hushbox.app.notification

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.di.NotificationServiceEntryPoint
import com.hushbox.app.di.TimeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class HushboxNotificationListenerService : NotificationListenerService() {

    private lateinit var repository: NotificationRepository
    private lateinit var applicationScope: CoroutineScope
    private lateinit var timeProvider: TimeProvider

    override fun onCreate() {
        super.onCreate()
        val entryPoint = NotificationServiceEntryPoint.resolve(applicationContext)
        repository = entryPoint.notificationRepository()
        applicationScope = entryPoint.applicationScope()
        timeProvider = entryPoint.timeProvider()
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
        applicationScope.launch {
            repository.recordEventForKey(
                notificationKey = sbn.key,
                eventType = NotificationEventType.REMOVED,
                timestamp = timeProvider.nowMillis(),
            )
        }
    }
}
