package com.hushbox.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hushbox.app.di.NotificationServiceEntryPoint

/**
 * Обрабатывает нажатие кнопки "Включить DND"/"Выключить DND" в сводке статус-бара
 * ([HushboxStatusNotifier]) — переключает ручной флаг тихого режима ([DndStateStore.toggleManual]).
 * BroadcastReceiver, а не Activity — по той же причине, что и [NotificationDisableReceiver]: не
 * открывать UI и не сворачивать текущее приложение пользователя ради разового действия.
 * [HushboxStatusNotifier] сам перерисует уведомление с новым текстом кнопки — он подписан на
 * [DndStateStore.manualEnabled] в своём `start()`.
 */
class DndToggleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val entryPoint = NotificationServiceEntryPoint.resolve(context)
        entryPoint.dndStateStore().toggleManual()
    }
}
