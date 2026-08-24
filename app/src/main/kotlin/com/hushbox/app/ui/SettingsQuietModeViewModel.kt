package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import com.hushbox.app.notification.QuietModeStateStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Экран «Настройки → Тихий режим» (см. [SettingsQuietModeScreen]) — тонкая обёртка над [QuietModeStateStore],
 *  добавляющая только удобную конвертацию часов в минуты для расписания. Ручной тумблер "здесь и
 *  сейчас" (см. [QuietModeStateStore.enableManual]/[QuietModeStateStore.toggleManual]) на этот экран не
 *  выведен — включается только кнопкой в шторке ([com.hushbox.app.notification.QuietModeToggleReceiver])
 *  или системным DND. */
@HiltViewModel
class SettingsQuietModeViewModel @Inject constructor(
    private val quietModeStateStore: QuietModeStateStore,
) : ViewModel() {

    val scheduleEnabled: StateFlow<Boolean> = quietModeStateStore.scheduleEnabled
    fun setScheduleEnabled(enabled: Boolean) = quietModeStateStore.setScheduleEnabledByUser(enabled)

    val scheduleStartMinute: StateFlow<Int> = quietModeStateStore.scheduleStartMinute
    val scheduleEndMinute: StateFlow<Int> = quietModeStateStore.scheduleEndMinute

    fun setScheduleStartMinute(minute: Int) = quietModeStateStore.setScheduleWindow(minute, scheduleEndMinute.value)
    fun setScheduleEndMinute(minute: Int) = quietModeStateStore.setScheduleWindow(scheduleStartMinute.value, minute)

    val scheduleDaysMask: StateFlow<Int> = quietModeStateStore.scheduleDaysMask
    fun toggleScheduleDay(dayBit: Int) = quietModeStateStore.setScheduleDaysMask(scheduleDaysMask.value xor dayBit)

    val respectWhitelist: StateFlow<Boolean> = quietModeStateStore.respectWhitelist
    fun setRespectWhitelist(value: Boolean) = quietModeStateStore.setRespectWhitelist(value)

    val queueImportantEnabled: StateFlow<Boolean> = quietModeStateStore.queueImportantEnabled
    fun setQueueImportantEnabled(value: Boolean) = quietModeStateStore.setQueueImportantEnabled(value)

    val syncSystemDnd: StateFlow<Boolean> = quietModeStateStore.syncSystemDnd
    fun setSyncSystemDnd(value: Boolean) = quietModeStateStore.setSyncSystemDnd(value)
}
