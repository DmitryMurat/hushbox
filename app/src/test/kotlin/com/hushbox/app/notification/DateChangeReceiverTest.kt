package com.hushbox.app.notification

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Гейт action в [DateChangeReceiver]: implicit DATE/TIME/TIMEZONE плюс явный будильник без
 * action. Чужой action — no-op (UnsafeProtectedBroadcastReceiver).
 */
@RunWith(RobolectricTestRunner::class)
class DateChangeReceiverTest {

    @Test
    fun `accepts date time and timezone system broadcasts`() {
        assertTrue(isAcceptedDateChangeAction(Intent.ACTION_DATE_CHANGED))
        assertTrue(isAcceptedDateChangeAction(Intent.ACTION_TIME_CHANGED))
        assertTrue(isAcceptedDateChangeAction(Intent.ACTION_TIMEZONE_CHANGED))
    }

    @Test
    fun `accepts a null action from the explicit midnight PendingIntent`() {
        assertTrue(isAcceptedDateChangeAction(null))
    }

    @Test
    fun `rejects a spoofed action that is not a date-change broadcast`() {
        assertFalse(isAcceptedDateChangeAction(Intent.ACTION_BOOT_COMPLETED))
        assertFalse(isAcceptedDateChangeAction("com.example.SPOOF"))
    }
}
