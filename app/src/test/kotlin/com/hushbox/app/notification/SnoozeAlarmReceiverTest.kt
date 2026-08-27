package com.hushbox.app.notification

import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.NotificationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNotificationManager

/**
 * Покрывает [showSnoozeReminder] — саму бизнес-логику показа напоминания, вызываемую
 * [SnoozeAlarmReceiver.onReceive]. Сам `onReceive()`/EntryPoint не тестируется юнит-тестом — как и
 * у остальных системных receiver'ов проекта (см. [NotificationDisableReceiver]/
 * [com.hushbox.app.boot.BootCompletedReceiver]), Hilt-компонент под Robolectric недоступен
 * (см. robolectric.properties).
 */
@RunWith(RobolectricTestRunner::class)
class SnoozeAlarmReceiverTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var shadowNotificationManager: ShadowNotificationManager

    @Before
    fun setUp() {
        ensureSnoozeReminderChannel(context)
        shadowNotificationManager = shadowOf(context.getSystemService(NotificationManager::class.java))
        shadowNotificationManager.setNotificationsEnabled(true)
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun `shows the original title and text, with text as the big-style body`() {
        showSnoozeReminder(context, sampleNotification(id = 1, title = "Original title", text = "Original text"))

        val notification = shadowNotificationManager.getNotification(SNOOZE_NOTIFICATION_ID_OFFSET + 1)
        assertEquals("Original title", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Original text", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("Original text", notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals(Notification.VISIBILITY_SECRET, notification.visibility)
    }

    @Test
    fun `is auto-cancelable`() {
        showSnoozeReminder(context, sampleNotification(id = 1))

        val notification = shadowNotificationManager.getNotification(SNOOZE_NOTIFICATION_ID_OFFSET + 1)
        assertEquals(Notification.FLAG_AUTO_CANCEL, notification.flags and Notification.FLAG_AUTO_CANCEL)
    }

    @Test
    fun `is silently skipped when notifications are disabled`() {
        shadowNotificationManager.setNotificationsEnabled(false)

        showSnoozeReminder(context, sampleNotification(id = 1))

        assertNull(shadowNotificationManager.getNotification(SNOOZE_NOTIFICATION_ID_OFFSET + 1))
    }

    private fun sampleNotification(id: Long, title: String? = "Title", text: String? = "Text") = NotificationEntity(
        id = id,
        notificationKey = "key-$id",
        packageName = "com.example.app",
        title = title,
        text = text,
        postedAt = 1_000,
    )

    private companion object {
        const val SNOOZE_NOTIFICATION_ID_OFFSET = 100_000
    }
}
