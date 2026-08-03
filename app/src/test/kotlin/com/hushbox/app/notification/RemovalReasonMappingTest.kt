package com.hushbox.app.notification

import android.service.notification.NotificationListenerService
import com.hushbox.app.data.local.NotificationEventType
import org.junit.Assert.assertEquals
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
    fun `app-initiated and other reasons fall back to generic REMOVED`() {
        assertEquals(
            NotificationEventType.REMOVED,
            removalReasonToEventType(NotificationListenerService.REASON_APP_CANCEL),
        )
        assertEquals(
            NotificationEventType.REMOVED,
            removalReasonToEventType(NotificationListenerService.REASON_CANCEL_ALL),
        )
    }
}
