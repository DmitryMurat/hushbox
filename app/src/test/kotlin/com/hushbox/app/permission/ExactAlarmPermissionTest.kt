package com.hushbox.app.permission

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.testutil.peekNext
import com.hushbox.app.testutil.shadowAlarmManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
class ExactAlarmPermissionTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Config(sdk = [Build.VERSION_CODES.R])
    @Test
    fun `isGranted is always true below Android 12`() {
        assertTrue(ExactAlarmPermission.isGranted(context))
    }

    @Config(sdk = [Build.VERSION_CODES.S])
    @Test
    fun `isGranted reflects AlarmManager canScheduleExactAlarms on Android 12+`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertFalse(ExactAlarmPermission.isGranted(context))

        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        assertTrue(ExactAlarmPermission.isGranted(context))
    }

    @Test
    fun `settingsIntent targets this app's exact alarm settings screen`() {
        val intent = ExactAlarmPermission.settingsIntent(context)

        assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, intent.action)
        assertEquals("package:${context.packageName}", intent.data.toString())
    }

    @Config(sdk = [Build.VERSION_CODES.S])
    @Test
    fun `setExactAndAllowWhileIdleOrFallback still schedules when exact alarms are denied`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            0,
            Intent("com.hushbox.app.test.EXACT_ALARM_FALLBACK"),
            PendingIntent.FLAG_IMMUTABLE,
        )
        var denied = false

        alarmManager.setExactAndAllowWhileIdleOrFallback(123_456L, pending, onExactDenied = { denied = true })

        val alarm = context.shadowAlarmManager().peekNext()!!
        assertEquals(123_456L, alarm.triggerAtMs)
        assertTrue(alarm.isAllowWhileIdle)
        assertTrue(denied)
    }
}
