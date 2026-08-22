package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import com.hushbox.app.notification.DndStateStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject

/** Экран «Настройки → Тихий режим (DND)» (см. [SettingsDndScreen]) — тонкая обёртка над
 *  [DndStateStore], добавляющая только удобные конвертации (быстрые таймеры, часы вместо минут). */
@HiltViewModel
class SettingsDndViewModel @Inject constructor(
    private val dndStateStore: DndStateStore,
) : ViewModel() {

    val manualEnabled: StateFlow<Boolean> = dndStateStore.manualEnabled

    fun setManualEnabled(enabled: Boolean) {
        if (enabled) dndStateStore.enableManual(untilMillis = null) else dndStateStore.disableManual()
    }

    fun enableManualFor(duration: Duration) {
        dndStateStore.enableManual(System.currentTimeMillis() + duration.toMillis())
    }

    /** Включает бессрочно "до утра" — до ближайших 08:00 (сегодня, если ещё не наступило, иначе завтра). */
    fun enableManualUntilMorning(now: LocalDateTime = LocalDateTime.now()) {
        var morning = now.toLocalDate().atTime(8, 0)
        if (!morning.isAfter(now)) morning = morning.plusDays(1)
        dndStateStore.enableManual(morning.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
    }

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
