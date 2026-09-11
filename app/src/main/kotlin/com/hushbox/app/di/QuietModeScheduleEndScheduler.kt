package com.hushbox.app.di

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.getSystemService
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.QuietModeScheduleEndReceiver
import com.hushbox.app.notification.QuietModeStateStore
import com.hushbox.app.permission.setExactAndAllowWhileIdleOrFallback
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

private const val SCHEDULE_END_REQUEST_CODE = 1
private const val SCHEDULE_START_REQUEST_CODE = 2

/**
 * Планирует ежедневные `AlarmManager`-будильники на **начало** и **конец** окна расписания тихого
 * режима ([QuietModeStateStore.scheduleStartMinute] / [scheduleEndMinute]).
 *
 * Конец — показать накопленные важные ([QueuedImportantNotifier]), если окно реально закрылось.
 * Начало — пересобрать заголовок шторки ([HushboxStatusNotifier.refresh]): `isActiveNow()` сам по
 * себе не эмитит Flow, без будильника заголовок «тихий режим» мог отстать до следующего
 * уведомления.
 *
 * [QuietModeStateStore.scheduleDaysMask] при планировании не учитывается — проверка
 * [QuietModeStateStore.isActiveNow] в ресивере; холостой день — no-op.
 */
@Singleton
class QuietModeScheduleEndScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val quietModeStateStore: QuietModeStateStore,
    private val processingStateStore: ProcessingStateStore,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    fun start() {
        applicationScope.launch {
            combine(
                quietModeStateStore.scheduleEnabled,
                quietModeStateStore.scheduleStartMinute,
                quietModeStateStore.scheduleEndMinute,
            ) { enabled, startMinute, endMinute -> Triple(enabled, startMinute, endMinute) }
                .collect { reschedule() }
        }
    }

    /** Пересчитывает оба будильника — из [start], из [QuietModeScheduleEndReceiver] после
     *  срабатывания и из [ExactAlarmRescheduler] после выдачи точных будильников. */
    fun reschedule() {
        cancel()
        if (!quietModeStateStore.scheduleEnabled.value) return
        scheduleNext(quietModeStateStore.scheduleStartMinute.value, SCHEDULE_START_REQUEST_CODE, QuietModeScheduleEndReceiver.BOUNDARY_START)
        scheduleNext(quietModeStateStore.scheduleEndMinute.value, SCHEDULE_END_REQUEST_CODE, QuietModeScheduleEndReceiver.BOUNDARY_END)
    }

    private fun scheduleNext(minuteOfDay: Int, requestCode: Int, boundary: String) {
        val now = LocalDateTime.now()
        var next = now.withHour(minuteOfDay / 60).withMinute(minuteOfDay % 60).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val triggerAt = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val alarmManager = context.getSystemService<AlarmManager>() ?: return
        alarmManager.setExactAndAllowWhileIdleOrFallback(
            triggerAt,
            pendingIntent(requestCode, boundary),
            onExactDenied = processingStateStore::markExactAlarmPermissionNeeded,
        )
    }

    private fun cancel() {
        val alarmManager = context.getSystemService<AlarmManager>() ?: return
        alarmManager.cancel(pendingIntent(SCHEDULE_START_REQUEST_CODE, QuietModeScheduleEndReceiver.BOUNDARY_START))
        alarmManager.cancel(pendingIntent(SCHEDULE_END_REQUEST_CODE, QuietModeScheduleEndReceiver.BOUNDARY_END))
    }

    private fun pendingIntent(requestCode: Int, boundary: String): PendingIntent {
        val intent = Intent(context, QuietModeScheduleEndReceiver::class.java)
            .putExtra(QuietModeScheduleEndReceiver.EXTRA_BOUNDARY, boundary)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
