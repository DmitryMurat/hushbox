package com.hushbox.app.di

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.getSystemService
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.EXTRA_SNOOZE_NOTIFICATION_ID
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.SnoozeAlarmReceiver
import com.hushbox.app.notification.showSnoozeReminder
import com.hushbox.app.permission.setExactAndAllowWhileIdleOrFallback
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Планирует/отменяет точные будильники `AlarmManager` для "Отложить уведомление" — принимает их
 * [SnoozeAlarmReceiver]. Реальное время срабатывания (в отличие от прежнего периодического опроса
 * через WorkManager) с точностью до минуты, включая работу в Doze
 * (`setExactAndAllowWhileIdle`) — но требует разрешения "Будильники и напоминания", см.
 * [com.hushbox.app.permission.ExactAlarmPermission].
 */
@Singleton
class SnoozeAlarmScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: NotificationRepository,
    private val processingStateStore: ProcessingStateStore,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    /** Перерасставляет будильники для всех ещё отложенных уведомлений — вызывается на каждом
     *  старте процесса (см. [AppEntryPoint.startBackgroundWork]), т.к. система сбрасывает все
     *  AlarmManager-будильники при перезагрузке устройства, а WorkManager-подобного
     *  автовосстановления у точных alarm'ов нет. */
    fun start() {
        applicationScope.launch { rescheduleAllPending() }
    }

    fun schedule(notificationId: Long, until: Long) {
        val alarmManager = context.getSystemService<AlarmManager>() ?: return
        alarmManager.setExactAndAllowWhileIdleOrFallback(
            until,
            pendingIntent(notificationId),
            onExactDenied = processingStateStore::markExactAlarmPermissionNeeded,
        )
    }

    fun cancel(notificationId: Long) {
        context.getSystemService<AlarmManager>()?.cancel(pendingIntent(notificationId))
    }

    // internal, а не private — юнит-тест прогоняет её напрямую с уже наполненной БД, без гонки со start().
    // now параметром — тот же тест подставляет фиксированное время.
    internal suspend fun rescheduleAllPending(now: Long = System.currentTimeMillis()) {
        for (notification in repository.getAllSnoozed()) {
            val until = notification.snoozedUntil ?: continue
            if (until <= now) {
                // Время напоминания прошло, пока устройство было выключено. Alarm «в прошлое»
                // на части прошивок выстреливает дублем, на части теряется — вместо этого
                // показываем напоминание сразу и снимаем отложенность (тот же путь, что и
                // SnoozeAlarmReceiver на срабатывании).
                showSnoozeReminder(context, notification)
                repository.setSnoozedUntil(notification.id, null)
            } else {
                schedule(notification.id, until)
            }
        }
    }

    private fun pendingIntent(notificationId: Long): PendingIntent {
        val intent = Intent(context, SnoozeAlarmReceiver::class.java)
            .putExtra(EXTRA_SNOOZE_NOTIFICATION_ID, notificationId)
        return PendingIntent.getBroadcast(
            context,
            notificationId.toInt(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
