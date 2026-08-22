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
                handleScheduleEnd(entryPoint.quietModeStateStore(), entryPoint.queuedImportantNotifier())
            } finally {
                pendingResult.finish()
            }
        }
        entryPoint.quietModeScheduleEndScheduler().reschedule()
    }
}

/** Тело обработчика будильника, вынесенное в отдельную функцию ради юнит-теста (сам receiver
 *  резолвит зависимости через Hilt-EntryPoint, недоступный под Robolectric — см. прецедент
 *  [showSnoozeReminder] в SnoozeAlarmReceiver.kt). Показывает накопленные важные уведомления, только
 *  если тихий режим к моменту срабатывания действительно закончился, а не продлён ручным включением
 *  поверх истёкшего расписания. */
internal suspend fun handleScheduleEnd(quietModeStateStore: QuietModeStateStore, queuedImportantNotifier: QueuedImportantNotifier) {
    if (!quietModeStateStore.isActiveNow()) {
        queuedImportantNotifier.showQueuedIfEnabled()
    }
}
