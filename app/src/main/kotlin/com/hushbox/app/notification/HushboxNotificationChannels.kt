package com.hushbox.app.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.content.getSystemService
import com.hushbox.app.R

/**
 * Канал для ongoing-уведомления со сводкой в статус-баре (P1). IMPORTANCE_LOW, чтобы
 * уведомление по умолчанию попадало в раздел "Тихие" шторки, а не всплывало наверх
 * как обычное. setOnlyAlertOnce(true) на самом уведомлении не даёт звуку/вибрации
 * срабатывать повторно при каждом обновлении счётчика.
 */
const val STATUS_CHANNEL_ID = "hushbox_status"

fun ensureStatusChannel(context: Context) {
    val channel = NotificationChannel(
        STATUS_CHANNEL_ID,
        context.getString(R.string.channel_status_name),
        NotificationManager.IMPORTANCE_LOW,
    ).apply {
        description = context.getString(R.string.channel_status_description)
        setShowBadge(false)
    }
    context.getSystemService<NotificationManager>()?.createNotificationChannel(channel)
}

/**
 * Канал для повторного показа отложенного ("Отложить уведомление") оповещения, когда наступает
 * выбранное пользователем время (см. SnoozeCheckWorker). IMPORTANCE_DEFAULT — со звуком, но без
 * heads-up, пользователь сам явно попросил напомнить именно сейчас.
 */
const val SNOOZE_REMINDER_CHANNEL_ID = "hushbox_snooze_reminder"

fun ensureSnoozeReminderChannel(context: Context) {
    val channel = NotificationChannel(
        SNOOZE_REMINDER_CHANNEL_ID,
        context.getString(R.string.channel_snooze_reminder_name),
        NotificationManager.IMPORTANCE_DEFAULT,
    ).apply {
        description = context.getString(R.string.channel_snooze_reminder_description)
    }
    context.getSystemService<NotificationManager>()?.createNotificationChannel(channel)
}

/**
 * Канал для повторного показа важных уведомлений, накопленных за время тихого режима (настройка
 * «Важные уведомления», см. [QuietModeStateStore.queueImportantEnabled]/[QueuedImportantNotifier]).
 * IMPORTANCE_DEFAULT — по той же логике, что и [SNOOZE_REMINDER_CHANNEL_ID]: пользователь явно
 * попросил показать их сейчас.
 */
const val QUIET_MODE_QUEUED_CHANNEL_ID = "hushbox_quiet_mode_queued"

fun ensureQuietModeQueuedChannel(context: Context) {
    val channel = NotificationChannel(
        QUIET_MODE_QUEUED_CHANNEL_ID,
        context.getString(R.string.channel_quiet_mode_queued_name),
        NotificationManager.IMPORTANCE_DEFAULT,
    ).apply {
        description = context.getString(R.string.channel_quiet_mode_queued_description)
    }
    context.getSystemService<NotificationManager>()?.createNotificationChannel(channel)
}
