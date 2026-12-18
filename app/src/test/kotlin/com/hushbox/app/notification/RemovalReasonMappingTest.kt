package com.hushbox.app.notification

import android.service.notification.NotificationListenerService
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.repository.RemovalContentMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemovalReasonMappingTest {

    @Test
    fun `click reason maps to OPENED`() {
        assertEquals(
            NotificationEventType.OPENED,
            removalReasonToEventType(NotificationListenerService.REASON_CLICK),
        )
    }

    @Test
    fun `cancel reason maps to DISMISSED`() {
        assertEquals(
            NotificationEventType.DISMISSED,
            removalReasonToEventType(NotificationListenerService.REASON_CANCEL),
        )
    }

    @Test
    fun `clear-all reason maps to DISMISSED`() {
        assertEquals(
            NotificationEventType.DISMISSED,
            removalReasonToEventType(NotificationListenerService.REASON_CANCEL_ALL),
        )
    }

    @Test
    fun `app-initiated and other reasons fall back to generic REMOVED`() {
        assertEquals(
            NotificationEventType.REMOVED,
            removalReasonToEventType(NotificationListenerService.REASON_APP_CANCEL),
        )
    }

    @Test
    fun `group summary cancellation is treated the same as a user swipe`() {
        assertEquals(
            NotificationEventType.DISMISSED,
            removalReasonToEventType(NotificationListenerService.REASON_GROUP_SUMMARY_CANCELED),
        )
    }

    @Test
    fun `our own cancelNotification for hidden LOW notifications falls back to generic REMOVED, not DISMISSED`() {
        // HushboxNotificationListenerService скрывает "Скрытые" через cancelNotification(), что
        // приходит сюда с REASON_LISTENER_CANCEL — это не должно выглядеть как implicit-дизлайк
        // пользователя (см. recordEventForKey), иначе автоскрытие раскручивало бы понижение
        // приоритета по кругу.
        assertEquals(
            NotificationEventType.REMOVED,
            removalReasonToEventType(NotificationListenerService.REASON_LISTENER_CANCEL),
        )
    }

    @Test
    fun `removal content match keeps package title and text of a normal notification`() {
        assertEquals(
            RemovalContentMatch("ru.setka", "новая вакансия для вас", "по фильтрам"),
            removalContentMatchOrNull(
                isGroupSummary = false,
                systemRedacted = false,
                packageName = "ru.setka",
                title = "новая вакансия для вас",
                text = "по фильтрам",
            ),
        )
    }

    @Test
    fun `removal content match is skipped for a group summary, redacted text, and an empty notification`() {
        assertNull(
            removalContentMatchOrNull(
                isGroupSummary = true,
                systemRedacted = false,
                packageName = "ru.setka",
                title = "новая вакансия для вас",
                text = "по фильтрам",
            ),
        )
        assertNull(
            removalContentMatchOrNull(
                isGroupSummary = false,
                systemRedacted = true,
                packageName = "ru.setka",
                title = "новая вакансия для вас",
                text = "по фильтрам",
            ),
        )
        assertNull(
            removalContentMatchOrNull(
                isGroupSummary = false,
                systemRedacted = false,
                packageName = "ru.setka",
                title = null,
                text = "",
            ),
        )
    }
}
