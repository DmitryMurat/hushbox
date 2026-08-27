package com.hushbox.app.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Компонент включается/выключается через PackageManager из ProcessingStateStore.setAutostartEnabled,
 * поэтому получает BOOT_COMPLETED только пока включён тумблер "Автозапуск" в Настройках. Создаётся
 * системой напрямую (как и HushboxNotificationListenerService), поэтому зависимости — через EntryPoint.
 *
 * Сам [onReceive] намеренно пустой после проверки action: получение protected broadcast уже
 * поднимает процесс (`Application.onCreate` → `startBackgroundWork`), listener и сводку поднимает
 * система. `startActivity(MainActivity)` на Android 10+ часто молча блокируется Background Activity
 * Launch — тумблер обещает фоновую готовность после reboot, а не всплытие Activity на экран.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
    }
}
