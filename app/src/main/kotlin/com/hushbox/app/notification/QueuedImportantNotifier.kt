package com.hushbox.app.notification

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.hushbox.app.R
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

// Отдельный диапазон id, чтобы не пересечься со STATUS_NOTIFICATION_ID и со SNOOZE_REMINDER_*.
private const val QUIET_MODE_QUEUED_NOTIFICATION_ID_OFFSET = 200_000

/**
 * Показывает по одному все важные уведомления (`Priority.IMPORTANT`), накопленные за время тихого
 * режима — настройка «Важные уведомления» (см. [QuietModeStateStore.queueImportantEnabled]).
 * Помеченные [NotificationEntity.queuedForQuietMode] строки ставит [NotificationIngestionUseCase.ingest];
 * этот класс только забирает их и репостит, по образцу [showSnoozeReminder].
 *
 * Подписан на [QuietModeStateStore.manualQuietModeEnded] — единственное событие "ручной тихий режим
 * закончился" (ручное выключение и автоистечение таймера идут через один и тот же
 * [QuietModeStateStore.disableManual]). Завершение тихого режима по расписанию триггерит показ
 * отдельно, через [QuietModeScheduleEndReceiver], вызывающий [showQueuedIfEnabled] напрямую.
 */
@Singleton
class QueuedImportantNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: NotificationRepository,
    private val quietModeStateStore: QuietModeStateStore,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    fun start() {
        applicationScope.launch {
            quietModeStateStore.manualQuietModeEnded.collect { showQueuedIfEnabled() }
        }
    }

    /** internal, а не private — юнит-тест вызывает её напрямую, минуя SharedFlow/applicationScope. */
    internal suspend fun showQueuedIfEnabled() {
        if (!quietModeStateStore.queueImportantEnabled.value) return
        val queued = repository.getAllQueuedForQuietMode()
        if (queued.isEmpty()) return
        queued.forEach { showQueuedNotification(context, it) }
        repository.clearQueuedForQuietMode(queued.map { it.id })
    }
}

// internal, а не private — по тому же прецеденту, что и showSnoozeReminder (SnoozeAlarmReceiver.kt).
internal fun showQueuedNotification(context: Context, notification: NotificationEntity) {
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

    val builder = NotificationCompat.Builder(context, QUIET_MODE_QUEUED_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(notification.title ?: context.getString(R.string.notification_no_title))
        .setContentText(notification.text ?: context.getString(R.string.notification_no_text))
        .setStyle(NotificationCompat.BigTextStyle().bigText(notification.text))
        .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        .setAutoCancel(true)
        .setContentIntent(contentIntent)
    if (largeIcon != null) builder.setLargeIcon(largeIcon)

    manager.notify(QUIET_MODE_QUEUED_NOTIFICATION_ID_OFFSET + notification.id.toInt(), builder.build())
}
