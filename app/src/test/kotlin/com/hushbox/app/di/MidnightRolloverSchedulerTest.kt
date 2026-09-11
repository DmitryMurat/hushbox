package com.hushbox.app.di

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.notification.DateChangeReceiver
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.testutil.pendingIntent
import com.hushbox.app.testutil.peekNext
import com.hushbox.app.testutil.shadowAlarmManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class MidnightRolloverSchedulerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val zone: ZoneId = ZoneId.of("Europe/Moscow")
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var schedulerScope: CoroutineScope
    private lateinit var scheduler: MidnightRolloverScheduler

    @Before
    fun setUp() {
        context.resetHushboxSettingsStorage()
        processingStateStore = context.processingStateStore()
        schedulerScope = CoroutineScope(SupervisorJob())
        scheduler = MidnightRolloverScheduler(context, processingStateStore, schedulerScope)
    }

    @After
    fun tearDown() {
        schedulerScope.cancel()
    }

    @Test
    fun `reschedule sets an exact-and-allow-while-idle alarm at the next local midnight`() {
        val now = LocalDateTime.of(2026, 3, 15, 21, 30).atZone(zone).toInstant().toEpochMilli()
        val expected = LocalDateTime.of(2026, 3, 16, 0, 0).atZone(zone).toInstant().toEpochMilli()

        scheduler.reschedule(nowMillis = now, zone = zone)

        val alarm = context.shadowAlarmManager().peekNext()!!
        assertEquals(expected, alarm.triggerAtMs)
        assertTrue(alarm.isAllowWhileIdle)
        assertEquals(
            DateChangeReceiver::class.java.name,
            shadowOf(alarm.pendingIntent).savedIntent.component?.className,
        )
    }

    @Test
    fun `reschedule at exactly midnight points at the following midnight, not the current instant`() {
        val now = LocalDateTime.of(2026, 3, 16, 0, 0).atZone(zone).toInstant().toEpochMilli()
        val expected = LocalDateTime.of(2026, 3, 17, 0, 0).atZone(zone).toInstant().toEpochMilli()

        scheduler.reschedule(nowMillis = now, zone = zone)

        assertEquals(expected, context.shadowAlarmManager().peekNext()!!.triggerAtMs)
    }

    @Test
    fun `reschedule replaces a previously scheduled alarm rather than stacking a second one`() {
        val evening = LocalDateTime.of(2026, 3, 15, 21, 30).atZone(zone).toInstant().toEpochMilli()
        val later = LocalDateTime.of(2026, 3, 15, 23, 0).atZone(zone).toInstant().toEpochMilli()

        scheduler.reschedule(nowMillis = evening, zone = zone)
        scheduler.reschedule(nowMillis = later, zone = zone)

        val alarms = context.shadowAlarmManager().scheduledAlarms
        assertEquals(1, alarms.size)
        assertEquals(
            LocalDateTime.of(2026, 3, 16, 0, 0).atZone(zone).toInstant().toEpochMilli(),
            alarms.single().triggerAtMs,
        )
    }

    @Config(sdk = [26, 30, 34])
    @Test
    fun `nextMidnightEpochMilli is one second after 23-59-59`() {
        val now = LocalDateTime.of(2026, 3, 15, 23, 59, 59).atZone(zone).toInstant().toEpochMilli()
        assertEquals(1_000L, millisUntilNextMidnight(now, zone))
    }

    @Config(sdk = [android.os.Build.VERSION_CODES.S])
    @Test
    fun `reschedule marks exact alarm permission needed when exact alarms are denied`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val now = LocalDateTime.of(2026, 3, 15, 21, 30).atZone(zone).toInstant().toEpochMilli()

        scheduler.reschedule(nowMillis = now, zone = zone)

        assertTrue(processingStateStore.exactAlarmPermissionNeeded.value)
    }
}
