package com.hushbox.app.notification

import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.TemplateNotificationRow
import com.hushbox.app.notification.Priority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContentAffinitySeedTest {

    @Test
    fun `buildSignals infers dismiss from auto-hidden LOW without events`() {
        val notifications = listOf(
            row(id = 1, postedAt = 1_000, classified = Priority.LOW),
            row(id = 2, postedAt = 2_000, classified = Priority.LOW),
        )

        val signals = ContentAffinitySeed.buildSignals(notifications, events = emptyList(), excludeNotificationId = 2)

        assertEquals(1, signals.size)
        assertEquals(false, signals.single().isOpen)
        assertEquals(1_000L, signals.single().timestamp)
    }

    @Test
    fun `buildSignals skips current notification when it has no events yet`() {
        val notifications = listOf(
            row(id = 1, postedAt = 1_000, classified = Priority.LOW),
            row(id = 2, postedAt = 2_000, classified = Priority.LOW),
        )

        val signals = ContentAffinitySeed.buildSignals(notifications, events = emptyList(), excludeNotificationId = 2)

        assertEquals(1, signals.size)
    }

    @Test
    fun `foldSignals applies decay between historical signals`() {
        val dayMs = 24 * 60 * 60 * 1000L
        val signals = listOf(
            ContentAffinitySeed.Signal(1, isOpen = false, magnitude = 1.0),
            ContentAffinitySeed.Signal(1 + 30 * dayMs, isOpen = false, magnitude = 1.0),
        )

        val folded = ContentAffinitySeed.foldSignals("pkg", "push", "tpl", "preview", signals)!!

        assertEquals(0.0, folded.opens, 0.0001)
        assertEquals(1.5, folded.dismissals, 0.0001)
    }

    @Test
    fun `foldSignals returns null for empty signal list`() {
        assertNull(ContentAffinitySeed.foldSignals("pkg", "push", "tpl", "preview", emptyList()))
    }

    @Test
    fun `buildSignals maps MARKED_IMPORTANT to open`() {
        val notifications = listOf(row(id = 1, postedAt = 1_000, classified = Priority.LOW))
        val events = listOf(
            NotificationEventEntity(
                notificationId = 1,
                eventType = NotificationEventType.MARKED_IMPORTANT,
                timestamp = 5_000,
            ),
        )

        val signals = ContentAffinitySeed.buildSignals(notifications, events, excludeNotificationId = null)

        assertEquals(true, signals.single().isOpen)
        assertEquals(5_000L, signals.single().timestamp)
    }

    private fun row(
        id: Long,
        postedAt: Long,
        classified: Priority,
    ) = TemplateNotificationRow(
        notificationId = id,
        postedAt = postedAt,
        classifiedPriority = classified,
        correctedPriority = null,
    )
}
