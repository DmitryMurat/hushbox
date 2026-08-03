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

    private val channelResolver = NotificationChannelResolver { packageName, user, channelId ->
        if (channelId == null) {
            null
        } else {
            getNotificationChannels(packageName, user).firstOrNull { it.id == channelId }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val entryPoint = NotificationServiceEntryPoint.resolve(applicationContext)
        repository = entryPoint.notificationRepository()
        applicationScope = entryPoint.applicationScope()
        timeProvider = entryPoint.timeProvider()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
        val channelId = sbn.notification.channelId

        applicationScope.launch {
            val id = repository.upsert(
                NotificationEntity(
                    notificationKey = sbn.key,
                    packageName = sbn.packageName,
                    title = title,
                    text = text,
                    postedAt = sbn.postTime,
                ),
            )
            repository.recordEvent(
                NotificationEventEntity(
                    notificationId = id,
                    eventType = NotificationEventType.POSTED,
                    timestamp = sbn.postTime,
                ),
            )

            val appCategory = AppCategoryResolver.resolve(applicationContext, sbn.packageName)
            val channelImportance = channelResolver.resolve(sbn.packageName, sbn.user, channelId)?.importance
            repository.saveFeatures(
                NotificationFeatureExtractor.extract(
                    notificationId = id,
                    appCategory = appCategory,
                    channelId = channelId,
                    channelImportance = channelImportance,
                    title = title,
                    text = text,
                    postedAt = sbn.postTime,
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
