package com.hushbox.app.notification

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hushbox.app.R
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Периодически (см. [com.hushbox.app.di.SnoozeWorkScheduler]) проверяет, не наступило ли время у
 * отложенных через пункт меню "Отложить уведомление" оповещений (см.
 * [NotificationEntity.snoozedUntil]), и для каждого наступившего показывает повторное системное
 * уведомление с оригинальными заголовком/текстом/иконкой приложения-источника, затем снимает
 * отложенность — повторно откладывать уже показанное уведомление нужно заново через меню.
 */
@HiltWorker
class SnoozeCheckWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: NotificationRepository,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val due = repository.getDueSnoozed(System.currentTimeMillis())
        for (notification in due) {
            showReminder(notification)
            repository.setSnoozedUntil(notification.id, null)
        }
        return Result.success()
    }

    private fun showReminder(notification: NotificationEntity) {
        val manager = NotificationManagerCompat.from(applicationContext)
        if (!manager.areNotificationsEnabled()) return
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val largeIcon = runCatching {
            applicationContext.packageManager.getApplicationIcon(notification.packageName).toBitmap()
        }.getOrNull()

        val launchIntent = applicationContext.packageManager.getLaunchIntentForPackage(notification.packageName)
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(
                applicationContext,
                notification.id.toInt(),
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

        val builder = NotificationCompat.Builder(applicationContext, SNOOZE_REMINDER_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(notification.title ?: applicationContext.getString(R.string.notification_no_title))
            .setContentText(notification.text ?: applicationContext.getString(R.string.notification_no_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(notification.text))
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
        if (largeIcon != null) builder.setLargeIcon(largeIcon)

        manager.notify(SNOOZE_REMINDER_NOTIFICATION_ID_OFFSET + notification.id.toInt(), builder.build())
    }

    private companion object {
        // Отдельный диапазон id, чтобы не пересечься с STATUS_NOTIFICATION_ID и другими
        // системными уведомлениями hushbox.
        const val SNOOZE_REMINDER_NOTIFICATION_ID_OFFSET = 100_000
    }
}
