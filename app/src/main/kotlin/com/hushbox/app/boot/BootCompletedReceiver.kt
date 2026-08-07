package com.hushbox.app.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hushbox.app.ui.MainActivity

/**
 * Компонент включается/выключается через PackageManager из ProcessingStateStore.setAutostartEnabled,
 * поэтому получает BOOT_COMPLETED только пока включён тумблер "Автозапуск" в Настройках. Создаётся
 * системой напрямую (как и HushboxNotificationListenerService), поэтому зависимости — через EntryPoint.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
