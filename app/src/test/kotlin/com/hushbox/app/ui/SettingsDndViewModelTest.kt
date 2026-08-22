package com.hushbox.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.notification.DndStateStore
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [SettingsDndViewModel] — тонкая обёртка над [DndStateStore] для расписания тихих часов (часы
 * вместо минут). Ручной тумблер "здесь и сейчас" на этот экран не выведен (см. [DndStateStore]
 * напрямую — [com.hushbox.app.notification.DndStateStoreTest]), поэтому здесь не тестируется.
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
