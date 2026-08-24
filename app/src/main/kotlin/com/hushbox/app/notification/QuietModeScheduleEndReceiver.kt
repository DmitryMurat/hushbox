package com.hushbox.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hushbox.app.di.NotificationServiceEntryPoint
import kotlinx.coroutines.launch

/**
 * Принимает ежедневный `AlarmManager`-будильник от [com.hushbox.app.di.QuietModeScheduleEndScheduler],
 * взведённый на время конца расписания тихого режима ([QuietModeStateStore.scheduleEndMinute]).
 * Если к моменту срабатывания тихий режим действительно закончился (а не продлён ручным включением
 * поверх расписания), показывает накопленные важные уведомления — тот же путь, что и у ручного
 * выключения, но без общего события [QuietModeStateStore.manualQuietModeEnded], которое отражает
 * только ручной режим.
 */
class QuietModeScheduleEndReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val entryPoint = NotificationServiceEntryPoint.resolve(context)
        val pendingResult = goAsync()
        entryPoint.applicationScope().launch {
            try {
                handleScheduleEnd(
                    entryPoint.quietModeStateStore(),
                    entryPoint.queuedImportantNotifier(),
                    entryPoint.statusNotifier(),
                )
            } finally {
                pendingResult.finish()
            }
        }
        entryPoint.quietModeScheduleEndScheduler().reschedule()
    }
}

/** Тело обработчика будильника, вынесенное в отдельную функцию ради юнит-теста (сам receiver
 *  резолвит зависимости через Hilt-EntryPoint, недоступный под Robolectric — см. прецедент
 *  [showSnoozeReminder] в SnoozeAlarmReceiver.kt). Показывает накопленные важные уведомления и
 *  пересчитывает заголовок шторки, только если тихий режим к моменту срабатывания действительно
 *  закончился, а не продлён ручным включением поверх истёкшего расписания. Без явного [refresh]
 *  заголовок шторки остался бы "…в тихом режиме" до следующего случайного триггера (новое
 *  уведомление, смена языка и т.п.) — см. HushboxStatusNotifier.start(), где пересборка привязана
 *  только к manualEnabled, а не к фактическому isActiveNow(). */
internal suspend fun handleScheduleEnd(
    quietModeStateStore: QuietModeStateStore,
    queuedImportantNotifier: QueuedImportantNotifier,
    statusNotifier: HushboxStatusNotifier,
) {
    if (!quietModeStateStore.isActiveNow()) {
        queuedImportantNotifier.showQueuedIfEnabled()
        statusNotifier.refresh()
    }
}
