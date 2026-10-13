package com.hushbox.app.notification

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hushbox.app.R
import com.hushbox.app.ui.isDynamicLauncherIcon
import com.hushbox.app.ui.toLauncherIconBitmap
import com.hushbox.app.data.local.NotificationEntity

/**
 * Общий репост уже сохранённого уведомления с оригинальными заголовком/текстом/иконкой
 * приложения-источника — тело для [showSnoozeReminder] (напоминание об отложенном) и
 * [showQueuedNotification] (важное, приглушённое тихим режимом). Различаются только канал
 * ([channelId]) и диапазон id ([notificationIdOffset]); всё остальное — permission-гейт,
 * `largeIcon`, launch-`PendingIntent`, [NotificationCompat.VISIBILITY_SECRET], BigText,
 * `autoCancel` — общее и не должно расходиться между двумя местами.
 */
internal fun repostStoredNotification(
    context: Context,
    notification: NotificationEntity,
    channelId: String,
    notificationIdOffset: Int,
) {
    val manager = NotificationManagerCompat.from(context)
    if (!manager.areNotificationsEnabled()) return
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        return
    }

    val largeIcon = runCatching {
        context.packageManager.getApplicationIcon(notification.packageName)
            .toLauncherIconBitmap(
                targetPx = 0,
                dynamic = isDynamicLauncherIcon(context, notification.packageName),
                resize = false,
            )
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

    val builder = NotificationCompat.Builder(context, channelId)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(notification.title ?: context.getString(R.string.notification_no_title))
        .setContentText(notification.text ?: context.getString(R.string.notification_no_text))
        .setStyle(NotificationCompat.BigTextStyle().bigText(notification.text))
        .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        .setAutoCancel(true)
        .setContentIntent(contentIntent)
    if (largeIcon != null) builder.setLargeIcon(largeIcon)

    manager.notify(notificationIdOffset + notification.id.toInt(), builder.build())
}
