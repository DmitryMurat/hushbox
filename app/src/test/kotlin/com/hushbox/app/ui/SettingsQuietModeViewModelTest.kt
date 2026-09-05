package com.hushbox.app.ui

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.quietModeStateStore
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.notification.QuietModeStateStore
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [SettingsQuietModeViewModel] — тонкая обёртка над [QuietModeStateStore] для расписания тихих часов.
 * Ручной тумблер "здесь и сейчас" на этот экран не выведен (см. [QuietModeStateStore]
 * напрямую — [com.hushbox.app.notification.QuietModeStateStoreTest]), поэтому здесь не тестируется.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsQuietModeViewModelTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var quietModeStateStore: QuietModeStateStore
    private lateinit var viewModel: SettingsQuietModeViewModel

    @Before
    fun setUp() {
        context.resetHushboxSettingsStorage()
        quietModeStateStore = context.quietModeStateStore()
        viewModel = SettingsQuietModeViewModel(quietModeStateStore)
    }

    @Test
    fun `setScheduleStartMinute and setScheduleEndMinute update one bound without touching the other`() {
        quietModeStateStore.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)

        viewModel.setScheduleStartMinute(22 * 60 + 30)

        assertEquals(22 * 60 + 30, quietModeStateStore.scheduleStartMinute.value)
        assertEquals(7 * 60, quietModeStateStore.scheduleEndMinute.value)

        viewModel.setScheduleEndMinute(6 * 60 + 15)

        assertEquals(22 * 60 + 30, quietModeStateStore.scheduleStartMinute.value)
        assertEquals(6 * 60 + 15, quietModeStateStore.scheduleEndMinute.value)
    }

    @Test
    fun `toggleScheduleDay flips only the given day's bit`() {
        val mondayBit = 1 shl 0
        val tuesdayBit = 1 shl 1
        quietModeStateStore.setScheduleDaysMask(mondayBit or tuesdayBit)

        viewModel.toggleScheduleDay(mondayBit)

        assertEquals(tuesdayBit, quietModeStateStore.scheduleDaysMask.value)

        viewModel.toggleScheduleDay(mondayBit)

        assertEquals(mondayBit or tuesdayBit, quietModeStateStore.scheduleDaysMask.value)
    }

    @Test
    fun `setQueueImportantEnabled delegates to the store`() {
        viewModel.setQueueImportantEnabled(true)

        assertEquals(true, quietModeStateStore.queueImportantEnabled.value)
    }
}
