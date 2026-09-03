package com.hushbox.app.notification

import com.hushbox.app.data.local.NotificationEventType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingListenerCancelStoreTest {

    private val store = PendingListenerCancelStore()

    @Test
    fun `deferRemovalIfPending returns false when key is not pending`() {
        assertFalse(
            store.deferRemovalIfPending(
                notificationKey = "k1",
                eventType = NotificationEventType.REMOVED,
                timestamp = 1L,
                reasonCode = 3,
            ),
        )
        assertNull(store.takeDeferredRemoval("k1"))
    }

    @Test
    fun `deferRemovalIfPending stores event while key is pending`() {
        store.markPending("k1")
        assertTrue(
            store.deferRemovalIfPending(
                notificationKey = "k1",
                eventType = NotificationEventType.REMOVED,
                timestamp = 42L,
                reasonCode = 8,
            ),
        )
        val deferred = store.takeDeferredRemoval("k1")
        assertEquals(NotificationEventType.REMOVED, deferred?.eventType)
        assertEquals(42L, deferred?.timestamp)
        assertEquals(8, deferred?.reasonCode)
        assertNull(store.takeDeferredRemoval("k1"))
    }

    @Test
    fun `clearPending stops further deferrals`() {
        store.markPending("k1")
        store.clearPending("k1")
        assertFalse(store.isPending("k1"))
        assertFalse(
            store.deferRemovalIfPending(
                notificationKey = "k1",
                eventType = NotificationEventType.REMOVED,
                timestamp = 1L,
                reasonCode = null,
            ),
        )
    }

    @Test
    fun `flush after persist keeps deferred removal even after clearPending`() {
        // Сценарий сервиса: markPending → early cancel → onNotificationRemoved defer →
        // persist → clearPending → takeDeferred (flush события в БД).
        store.markPending("k1")
        assertTrue(
            store.deferRemovalIfPending(
                notificationKey = "k1",
                eventType = NotificationEventType.REMOVED,
                timestamp = 99L,
                reasonCode = 8,
            ),
        )
        store.clearPending("k1")

        val deferred = store.takeDeferredRemoval("k1")
        assertEquals(NotificationEventType.REMOVED, deferred?.eventType)
        assertEquals(99L, deferred?.timestamp)
        assertEquals(8, deferred?.reasonCode)

        // После clearPending новые deferrals не принимаются, а уже забранный deferred исчезает.
        assertFalse(
            store.deferRemovalIfPending(
                notificationKey = "k1",
                eventType = NotificationEventType.REMOVED,
                timestamp = 100L,
                reasonCode = 8,
            ),
        )
        assertNull(store.takeDeferredRemoval("k1"))
    }
}
