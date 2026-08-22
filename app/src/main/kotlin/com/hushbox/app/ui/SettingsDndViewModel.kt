package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import com.hushbox.app.notification.DndStateStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Экран «Настройки → Тихий режим» (см. [SettingsDndScreen]) — тонкая обёртка над [DndStateStore],
 *  добавляющая только удобную конвертацию часов в минуты для расписания. Ручной тумблер "здесь и
 *  сейчас" (см. [DndStateStore.enableManual]/[DndStateStore.toggleManual]) на этот экран не
 *  выведен — включается только кнопкой в шторке ([com.hushbox.app.notification.DndToggleReceiver])
 *  или системным DND. */
@HiltViewModel
class SettingsDndViewModel @Inject constructor(
    private val dndStateStore: DndStateStore,
) : ViewModel() {

    val scheduleEnabled: StateFlow<Boolean> = dndStateStore.scheduleEnabled
    fun setScheduleEnabled(enabled: Boolean) = dndStateStore.setScheduleEnabled(enabled)

    val scheduleStartMinute: StateFlow<Int> = dndStateStore.scheduleStartMinute
    val scheduleEndMinute: StateFlow<Int> = dndStateStore.scheduleEndMinute

    fun setScheduleStartHour(hour: Int) = dndStateStore.setScheduleWindow(hour * 60, scheduleEndMinute.value)
    fun setScheduleEndHour(hour: Int) = dndStateStore.setScheduleWindow(scheduleStartMinute.value, hour * 60)

    val scheduleDaysMask: StateFlow<Int> = dndStateStore.scheduleDaysMask
    fun toggleScheduleDay(dayBit: Int) = dndStateStore.setScheduleDaysMask(scheduleDaysMask.value xor dayBit)

    val respectWhitelist: StateFlow<Boolean> = dndStateStore.respectWhitelist
    fun setRespectWhitelist(value: Boolean) = dndStateStore.setRespectWhitelist(value)

    val syncSystemDnd: StateFlow<Boolean> = dndStateStore.syncSystemDnd
    fun setSyncSystemDnd(value: Boolean) = dndStateStore.setSyncSystemDnd(value)
}
