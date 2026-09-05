package com.hushbox.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.di.NotificationServiceEntryPoint

/**
 * Обрабатывает нажатие кнопки "Отключить" в самой сводке статус-бара ([HushboxStatusNotifier]).
 * BroadcastReceiver, а не Activity — чтобы не открывать UI и не сворачивать текущее приложение
 * пользователя ради разового действия. Создаётся системой напрямую, поэтому зависимости — через
 * EntryPoint (как и HushboxNotificationListenerService/BootCompletedReceiver).
 */
class NotificationDisableReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!SqlCipherNative.ensureLoaded(context)) return
        val entryPoint = NotificationServiceEntryPoint.resolve(context)
        entryPoint.processingStateStore().setEnabled(false)
        entryPoint.quietModeStateStore().syncManualWithScheduleIfActive()
        // Не полагаемся только на collect() в HushboxStatusNotifier.start() — тот тоже отменит
        // уведомление по обновлению Flow, но с задержкой на диспетчеризацию корутины; здесь сразу
        // же убираем сводку из шторки, как того требует нажатая кнопка.
        NotificationManagerCompat.from(context).cancel(STATUS_NOTIFICATION_ID)
    }
}
