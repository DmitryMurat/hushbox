package com.hushbox.app.di

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.notification.QuietModeStateStore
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
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class QuietModeScheduleEndSchedulerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var quietModeStateStore: QuietModeStateStore
    private lateinit var schedulerScope: CoroutineScope
    private lateinit var scheduler: QuietModeScheduleEndScheduler

    @Before
    fun setUp() {
        context.getSharedPreferences("hushbox_settings", Context.MODE_PRIVATE).edit().clear().commit()
        quietModeStateStore = QuietModeStateStore(context)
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

        assertNull(shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm)
    }

    @Test
    fun `reschedule sets an exact-and-allow-while-idle alarm when the schedule is enabled`() {
        quietModeStateStore.setScheduleEnabled(true)
        quietModeStateStore.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)

        scheduler.reschedule()

        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        assertTrue(alarms.size == 2)
        assertTrue(alarms.all { it.isAllowWhileIdle })
    }

    @Test
    fun `reschedule replaces a previously scheduled alarm rather than stacking a second one`() {
        quietModeStateStore.setScheduleEnabled(true)
        quietModeStateStore.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)

        scheduler.reschedule()
        scheduler.reschedule()

        assertTrue(shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.size == 2)
    }
}
