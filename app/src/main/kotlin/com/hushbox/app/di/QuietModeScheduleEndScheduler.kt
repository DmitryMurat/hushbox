package com.hushbox.app.di

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.getSystemService
import com.hushbox.app.notification.QuietModeScheduleEndReceiver
import com.hushbox.app.notification.QuietModeStateStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

// Единственный будильник (не по одному на уведомление, как у SnoozeAlarmScheduler) — request code
// произвольный, но фиксированный, чтобы FLAG_UPDATE_CURRENT переиспользовал тот же PendingIntent.
private const val SCHEDULE_END_REQUEST_CODE = 1

/**
 * Планирует ежедневный `AlarmManager`-будильник на время конца расписания тихого режима
 * ([QuietModeStateStore.scheduleEndMinute]) — момент, когда нужно проверить, не пора ли показать
 * накопленные важные уведомления (см. [com.hushbox.app.notification.QueuedImportantNotifier]),
 * если тихий режим закончился именно по расписанию, а не вручную (для ручного режима есть
 * [QuietModeStateStore.manualQuietModeEnded], у расписания такого edge-триггера не было вовсе).
 *
 * Сознательно не учитывает [QuietModeStateStore.scheduleDaysMask] при планировании — будильник
 * ежедневный, а сама проверка "действительно ли тихий режим только что закончился"
 * ([QuietModeStateStore.isActiveNow]) выполняется уже в [QuietModeScheduleEndReceiver] на срабатывании.
 * Так проще, чем пересчитывать день недели следующего срабатывания, и не менее корректно: холостое
 * срабатывание в дни вне маски — просто no-op, т.к. [QuietModeStateStore.isActiveNow] в это время и
 * так уже `false`, а очередь важных пуста.
 */
@Singleton
class QuietModeScheduleEndScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val quietModeStateStore: QuietModeStateStore,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    /** Взводит будильник на текущих настройках и дальше пересчитывает его при каждом изменении
     *  расписания — вызывается на каждом старте процесса (см. [AppEntryPoint.startBackgroundWork]),
     *  т.к. система сбрасывает все AlarmManager-будильники при перезагрузке устройства. */
    fun start() {
        applicationScope.launch {
            combine(
                quietModeStateStore.scheduleEnabled,
                quietModeStateStore.scheduleEndMinute,
            ) { enabled, endMinute -> enabled to endMinute }.collect { reschedule() }
        }
    }

    /** Пересчитывает и переставляет будильник на ближайшее наступление [QuietModeStateStore.scheduleEndMinute] —
     *  вызывается и из [start], и из [QuietModeScheduleEndReceiver] после каждого срабатывания
     *  (взвести на завтра). internal — юнит-тест вызывает напрямую. */
    internal fun reschedule() {
        cancel()
        if (!quietModeStateStore.scheduleEnabled.value) return
        val endMinute = quietModeStateStore.scheduleEndMinute.value
        val now = LocalDateTime.now()
        var next = now.withHour(endMinute / 60).withMinute(endMinute % 60).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val triggerAt = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val alarmManager = context.getSystemService<AlarmManager>() ?: return
        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent())
    }

    private fun cancel() {
        context.getSystemService<AlarmManager>()?.cancel(pendingIntent())
    }

    private fun pendingIntent(): PendingIntent {
        val intent = Intent(context, QuietModeScheduleEndReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            SCHEDULE_END_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
