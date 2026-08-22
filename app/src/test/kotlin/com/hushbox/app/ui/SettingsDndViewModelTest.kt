package com.hushbox.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.notification.DndStateStore
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [SettingsDndViewModel] — тонкая обёртка над [DndStateStore], проверяем в основном конвертации,
 * которые сам стор не делает: быстрые таймеры и "до утра" с граничной логикой до/после 08:00.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsDndViewModelTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var dndStateStore: DndStateStore
    private lateinit var viewModel: SettingsDndViewModel

    @Before
    fun setUp() {
        context.getSharedPreferences("hushbox_settings", Context.MODE_PRIVATE).edit().clear().commit()
        dndStateStore = DndStateStore(context)
        viewModel = SettingsDndViewModel(dndStateStore)
    }

    @Test
    fun `enableManualFor sets a timer that expires after the given duration`() {
        val before = System.currentTimeMillis()

        viewModel.enableManualFor(Duration.ofMinutes(30))

        assertTrue(dndStateStore.manualEnabled.value)
        val until = dndStateStore.manualUntil.value
        assertTrue(until in (before + Duration.ofMinutes(29).toMillis())..(before + Duration.ofMinutes(31).toMillis()))
    }

    @Test
    fun `enableManualUntilMorning before 8am targets today's 8am`() {
        viewModel.enableManualUntilMorning(now = LocalDateTime.of(2026, 1, 5, 3, 0))

        assertEquals(
            LocalDateTime.of(2026, 1, 5, 8, 0),
            untilAsLocalDateTime(),
        )
    }

    @Test
    fun `enableManualUntilMorning after 8am targets tomorrow's 8am`() {
        viewModel.enableManualUntilMorning(now = LocalDateTime.of(2026, 1, 5, 14, 0))

        assertEquals(
            LocalDateTime.of(2026, 1, 6, 8, 0),
            untilAsLocalDateTime(),
        )
    }

    @Test
    fun `enableManualUntilMorning exactly at 8am targets tomorrow's 8am, not right now`() {
        viewModel.enableManualUntilMorning(now = LocalDateTime.of(2026, 1, 5, 8, 0))

        assertEquals(
            LocalDateTime.of(2026, 1, 6, 8, 0),
            untilAsLocalDateTime(),
        )
    }

    private fun untilAsLocalDateTime(): LocalDateTime =
        java.time.Instant.ofEpochMilli(dndStateStore.manualUntil.value).atZone(ZoneId.systemDefault()).toLocalDateTime()

    @Test
    fun `setScheduleStartHour and setScheduleEndHour convert hours to minutes without touching the other bound`() {
        dndStateStore.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)

        viewModel.setScheduleStartHour(22)

        assertEquals(22 * 60, dndStateStore.scheduleStartMinute.value)
        assertEquals(7 * 60, dndStateStore.scheduleEndMinute.value)

        viewModel.setScheduleEndHour(6)

        assertEquals(22 * 60, dndStateStore.scheduleStartMinute.value)
        assertEquals(6 * 60, dndStateStore.scheduleEndMinute.value)
    }

    @Test
    fun `toggleScheduleDay flips only the given day's bit`() {
        val mondayBit = 1 shl 0
        val tuesdayBit = 1 shl 1
        dndStateStore.setScheduleDaysMask(mondayBit or tuesdayBit)

        viewModel.toggleScheduleDay(mondayBit)

        assertEquals(tuesdayBit, dndStateStore.scheduleDaysMask.value)

        viewModel.toggleScheduleDay(mondayBit)

        assertEquals(mondayBit or tuesdayBit, dndStateStore.scheduleDaysMask.value)
    }
}
