package com.hushbox.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.di.NotificationServiceEntryPoint

/**
 * Обрабатывает нажатие кнопки "Включить тихий режим"/"Выключить тихий режим" в сводке статус-бара
 * ([HushboxStatusNotifier]) — переключает ручной флаг тихого режима ([QuietModeStateStore.toggleManual]).
 * BroadcastReceiver, а не Activity — по той же причине, что и [NotificationDisableReceiver]: не
 * открывать UI и не сворачивать текущее приложение пользователя ради разового действия.
 * [HushboxStatusNotifier] сам перерисует уведомление с новым текстом кнопки — он подписан на
 * [QuietModeStateStore.manualEnabled] в своём `start()`.
 *
 * EntryPoint — только внутри [goAsyncOffMain]: конструктор стора делает `runBlocking` по DataStore.
 */
class QuietModeToggleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        goAsyncOffMain {
            if (!SqlCipherNative.ensureLoaded(context)) return@goAsyncOffMain
            NotificationServiceEntryPoint.resolve(context).quietModeStateStore().toggleManual()
        }
    }
}
