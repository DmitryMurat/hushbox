package com.hushbox.app.di

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.notification.DateChangeReceiver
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
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class MidnightRolloverSchedulerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val zone: ZoneId = ZoneId.of("Europe/Moscow")
    private lateinit var schedulerScope: CoroutineScope
    private lateinit var scheduler: MidnightRolloverScheduler

    @Before
    fun setUp() {
        schedulerScope = CoroutineScope(SupervisorJob())
        scheduler = MidnightRolloverScheduler(context, schedulerScope)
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

        val alarm = shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm!!
        assertEquals(expected, alarm.triggerAtTime)
        assertTrue(alarm.isAllowWhileIdle)
        assertEquals(
            DateChangeReceiver::class.java.name,
            shadowOf(alarm.operation).savedIntent.component?.className,
        )
    }

    @Test
    fun `reschedule at exactly midnight points at the following midnight, not the current instant`() {
        val now = LocalDateTime.of(2026, 3, 16, 0, 0).atZone(zone).toInstant().toEpochMilli()
        val expected = LocalDateTime.of(2026, 3, 17, 0, 0).atZone(zone).toInstant().toEpochMilli()

        scheduler.reschedule(nowMillis = now, zone = zone)

        assertEquals(expected, shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm!!.triggerAtTime)
    }

    @Test
    fun `reschedule replaces a previously scheduled alarm rather than stacking a second one`() {
        val evening = LocalDateTime.of(2026, 3, 15, 21, 30).atZone(zone).toInstant().toEpochMilli()
        val later = LocalDateTime.of(2026, 3, 15, 23, 0).atZone(zone).toInstant().toEpochMilli()

        scheduler.reschedule(nowMillis = evening, zone = zone)
        scheduler.reschedule(nowMillis = later, zone = zone)

        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        assertEquals(1, alarms.size)
        assertEquals(
            LocalDateTime.of(2026, 3, 16, 0, 0).atZone(zone).toInstant().toEpochMilli(),
            alarms.single().triggerAtTime,
        )
    }

    @Config(sdk = [26, 30, 34])
    @Test
    fun `nextMidnightEpochMilli is one second after 23-59-59`() {
        val now = LocalDateTime.of(2026, 3, 15, 23, 59, 59).atZone(zone).toInstant().toEpochMilli()
        assertEquals(1_000L, millisUntilNextMidnight(now, zone))
    }
}
