package com.hushbox.app.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerBindingGuardTest {

    @Test
    fun `unknown listener SecurityException is the Android 15 shade rejection`() {
        val message = "Disallowed call from unknown notification listener: " +
            "android.service.notification.INotificationListener\$Stub\$Proxy@8616a19 " +
            "class android.service.notification.INotificationListener\$Stub\$Proxy"
        assertTrue(isUnknownNotificationListener(SecurityException(message)))
        assertFalse(isUnknownNotificationListener(SecurityException("does not have access")))
        assertFalse(isUnknownNotificationListener(SecurityException()))
        assertFalse(isUnknownNotificationListener(IllegalStateException(message)))
    }

    @Test
    fun `bitmap blob RuntimeException from getActiveNotifications is not unbound listener`() {
        // OPPO Android 8.1: createLegacyIconExtras → Bitmap.nativeCreateFromParcel.
        // Биндинг жив — requestRebind не вызываем, только глотаем чтение шторки.
        assertFalse(
            isUnknownNotificationListener(RuntimeException("Could not read bitmap blob.")),
        )
    }

    @Test
    fun `rebind is coalesced inside the interval and capped per window`() {
        val gate = ListenerRebindGate(
            minIntervalMs = 1_000L,
            maxPerWindow = 3,
            windowMs = 10_000L,
        )
        assertTrue(gate.allow(0L))
        assertFalse(gate.allow(999L))
        assertTrue(gate.allow(1_000L))
        assertTrue(gate.allow(2_000L))
        assertFalse(gate.allow(3_000L))
        assertTrue(gate.allow(10_000L))
    }
}