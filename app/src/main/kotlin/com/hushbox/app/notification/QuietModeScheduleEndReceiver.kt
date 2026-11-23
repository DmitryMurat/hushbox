package com.hushbox.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.di.NotificationServiceEntryPoint
import kotlinx.coroutines.runBlocking

/**
 * Принимает ежедневные `AlarmManager`-будильники от [com.hushbox.app.di.QuietModeScheduleEndScheduler]
 * на начало и конец окна расписания тихого режима.
 *
 * Конец ([BOUNDARY_END]): если тихий режим действительно закончился — показать накопленные важные
 * и пересобрать заголовок шторки.
 * Начало ([BOUNDARY_START]): если окно реально активно — только [HushboxStatusNotifier.refresh],
 * чтобы заголовок «тихий режим» не ждал следующего уведомления.
 *
 * EntryPoint — только внутри [goAsyncOffMain], иначе cold-start ANR на главном потоке.
 */
class QuietModeScheduleEndReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val boundary = intent.getStringExtra(EXTRA_BOUNDARY) ?: BOUNDARY_END
        goAsyncOffMain {
            if (!SqlCipherNative.ensureLoaded(context)) return@goAsyncOffMain
            val entryPoint = NotificationServiceEntryPoint.resolve(context)
            runBlocking {
                when (boundary) {
                    BOUNDARY_START -> handleScheduleStart(
                        entryPoint.quietModeStateStore(),
                        entryPoint.statusNotifier(),
                    )
                    else -> handleScheduleEnd(
                        entryPoint.quietModeStateStore(),
                        entryPoint.queuedImportantNotifier(),
                        entryPoint.statusNotifier(),
                    )
                }
            }
            entryPoint.quietModeScheduleEndScheduler().reschedule()
        }
    }

    companion object {
        const val EXTRA_BOUNDARY = "boundary"
        const val BOUNDARY_START = "start"
        const val BOUNDARY_END = "end"
    }
}

/** Начало окна расписания — только refresh шторки, если `isActiveNow()` уже true. */
internal suspend fun handleScheduleStart(
    quietModeStateStore: QuietModeStateStore,
    statusNotifier: HushboxStatusNotifier,
) {
    if (quietModeStateStore.isActiveNow()) {
        statusNotifier.refresh()
    }
}

/** Тело обработчика конца окна — см. прецедент [showSnoozeReminder] в SnoozeAlarmReceiver.kt. */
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
