package com.hushbox.app.di

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.quietModeStateStore
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.notification.QuietModeStateStore
import com.hushbox.app.testutil.peekNext
import com.hushbox.app.testutil.shadowAlarmManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QuietModeScheduleEndSchedulerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var quietModeStateStore: QuietModeStateStore
    private lateinit var schedulerScope: CoroutineScope
    private lateinit var scheduler: QuietModeScheduleEndScheduler

    @Before
    fun setUp() {
        context.resetHushboxSettingsStorage()
        quietModeStateStore = context.quietModeStateStore()
        schedulerScope = CoroutineScope(SupervisorJob())
        scheduler = QuietModeScheduleEndScheduler(context, quietModeStateStore, schedulerScope)
    }

    @After
    fun tearDown() {
        schedulerScope.cancel()
    }

    @Test
    fun `reschedule does nothing when the schedule is disabled`() {
        scheduler.reschedule()

        assertNull(context.shadowAlarmManager().peekNext())
    }

    @Test
    fun `reschedule sets an exact-and-allow-while-idle alarm when the schedule is enabled`() {
        quietModeStateStore.setScheduleEnabled(true)
        quietModeStateStore.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)

        scheduler.reschedule()

        val alarms = context.shadowAlarmManager().scheduledAlarms
        assertTrue(alarms.size == 2)
        assertTrue(alarms.all { it.isAllowWhileIdle })
    }

    @Test
    fun `reschedule replaces a previously scheduled alarm rather than stacking a second one`() {
        quietModeStateStore.setScheduleEnabled(true)
        quietModeStateStore.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)

        scheduler.reschedule()
        scheduler.reschedule()

        assertTrue(context.shadowAlarmManager().scheduledAlarms.size == 2)
    }
}
