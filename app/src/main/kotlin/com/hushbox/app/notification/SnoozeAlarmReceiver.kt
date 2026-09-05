package com.hushbox.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.di.NotificationServiceEntryPoint
import kotlinx.coroutines.launch

/** Extra с id уведомления ([NotificationEntity.id]) — кладётся [com.hushbox.app.di.SnoozeAlarmScheduler]
 *  в `PendingIntent`, адресующий этот receiver. */
const val EXTRA_SNOOZE_NOTIFICATION_ID = "com.hushbox.app.notification.EXTRA_SNOOZE_NOTIFICATION_ID"

// Отдельный диапазон id, чтобы не пересечься с STATUS_NOTIFICATION_ID и другими системными
// уведомлениями hushbox.
private const val SNOOZE_REMINDER_NOTIFICATION_ID_OFFSET = 100_000

/**
 * Принимает точный будильник `AlarmManager`, поставленный [com.hushbox.app.di.SnoozeAlarmScheduler]
 * при "Отложить уведомление" — показывает повторное системное уведомление с оригинальными
 * заголовком/текстом/иконкой приложения-источника и снимает отложенность. Создаётся системой
 * напрямую, поэтому зависимости — через EntryPoint (как и другие системные receiver'ы, см.
 * [NotificationDisableReceiver]/[com.hushbox.app.boot.BootCompletedReceiver]).
 */
class SnoozeAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val notificationId = intent.getLongExtra(EXTRA_SNOOZE_NOTIFICATION_ID, -1L)
        if (notificationId == -1L) return
        if (!SqlCipherNative.ensureLoaded(context)) return

        val entryPoint = NotificationServiceEntryPoint.resolve(context)
        val pendingResult = goAsync()
        entryPoint.applicationScope().launch {
            try {
                val repository = entryPoint.notificationRepository()
                repository.findById(notificationId)?.let { notification -> showSnoozeReminder(context, notification) }
                repository.setSnoozedUntil(notificationId, null)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

// internal, а не private — юнит-тест вызывает её напрямую, минуя onReceive()/EntryPoint (для
// которого, в отличие от бизнес-логики ниже, в проекте нет прецедента юнит-тестирования — см.
// NotificationDisableReceiver/BootCompletedReceiver, тоже без тестов на сам onReceive()).
internal fun showSnoozeReminder(context: Context, notification: NotificationEntity) =
    repostStoredNotification(
        context,
        notification,
        channelId = SNOOZE_REMINDER_CHANNEL_ID,
        notificationIdOffset = SNOOZE_REMINDER_NOTIFICATION_ID_OFFSET,
    )
