package com.hushbox.app.notification

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.hushbox.app.R
import com.hushbox.app.data.local.NotificationEntity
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
internal fun showSnoozeReminder(context: Context, notification: NotificationEntity) {
    val manager = NotificationManagerCompat.from(context)
    if (!manager.areNotificationsEnabled()) return
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        return
    }

    val largeIcon = runCatching {
        context.packageManager.getApplicationIcon(notification.packageName).toBitmap()
    }.getOrNull()

    val launchIntent = context.packageManager.getLaunchIntentForPackage(notification.packageName)
    val contentIntent = launchIntent?.let {
        PendingIntent.getActivity(
            context,
            notification.id.toInt(),
            it,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    val builder = NotificationCompat.Builder(context, SNOOZE_REMINDER_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(notification.title ?: context.getString(R.string.notification_no_title))
        .setContentText(notification.text ?: context.getString(R.string.notification_no_text))
        .setStyle(NotificationCompat.BigTextStyle().bigText(notification.text))
        .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        .setAutoCancel(true)
        .setContentIntent(contentIntent)
    if (largeIcon != null) builder.setLargeIcon(largeIcon)

    manager.notify(SNOOZE_REMINDER_NOTIFICATION_ID_OFFSET + notification.id.toInt(), builder.build())
}
