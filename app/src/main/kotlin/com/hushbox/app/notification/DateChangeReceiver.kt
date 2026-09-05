package com.hushbox.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.di.NotificationServiceEntryPoint
import kotlinx.coroutines.launch

/**
 * Пересчитывает «Сегодня» / шторку / виджеты, когда сменились календарные сутки. Источники:
 * явный будильник [com.hushbox.app.di.MidnightRolloverScheduler] (основной путь — полночь,
 * в том числе при спящем устройстве), ACTION_DATE_CHANGED / ACTION_TIME_CHANGED /
 * ACTION_TIMEZONE_CHANGED (запасной implicit-путь и ручной перевод часов), плюс явный
 * sendBroadcast из живого процесса в полночь.
 *
 * Room переисполняет [com.hushbox.app.data.repository.NotificationRepository.observeToday] только
 * по записи в таблицу notifications, а не по смене системной даты — поэтому
 * [DateChangeSignal.notifyDateChanged] заставляет today-зависимые Flow переподписаться, а
 * [HushboxStatusNotifier.refresh] сразу пересчитывает шторку и виджеты в окне [goAsync].
 */
class DateChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Protected-broadcast + явный PendingIntent без action (будильник/sendBroadcast
        // из MidnightRolloverScheduler). Чужой action — no-op, см. UnsafeProtectedBroadcastReceiver.
        if (!isAcceptedDateChangeAction(intent.action)) return
        if (!SqlCipherNative.ensureLoaded(context)) return
        val entryPoint = NotificationServiceEntryPoint.resolve(context)
        entryPoint.dateChangeSignal().notifyDateChanged()
        entryPoint.midnightRolloverScheduler().reschedule()
        val pendingResult = goAsync()
        entryPoint.applicationScope().launch {
            try {
                // refresh() сама обновляет и статус-уведомление, и оба виджета (см.
                // HushboxStatusNotifier.updateNotification → WidgetUpdater.updateAll) — здесь
                // дожидаемся её явно, чтобы pendingResult.finish() не завершил окно goAsync()
                // раньше, чем виджеты реально перерисуются.
                entryPoint.statusNotifier().refresh()
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/** `null` — явный PendingIntent/sendBroadcast без action от [com.hushbox.app.di.MidnightRolloverScheduler]. */
internal fun isAcceptedDateChangeAction(action: String?): Boolean =
    action == null || action in ACCEPTED_DATE_CHANGE_ACTIONS

private val ACCEPTED_DATE_CHANGE_ACTIONS = setOf(
    Intent.ACTION_DATE_CHANGED,
    Intent.ACTION_TIME_CHANGED,
    Intent.ACTION_TIMEZONE_CHANGED,
)
