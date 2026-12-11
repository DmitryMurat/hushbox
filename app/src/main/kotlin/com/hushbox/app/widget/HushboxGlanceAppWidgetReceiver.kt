package com.hushbox.app.widget

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import com.hushbox.app.di.WorkManagerStartup
import kotlin.concurrent.thread

internal const val WIDGET_BROADCAST_THREAD = "hushbox-widget"

/**
 * Системный broadcast виджета приходит сразу после bindApplication, иногда раньше, чем
 * hushbox-start успевает вызвать [WorkManager.getInstance]. Glance на vivo делает это
 * прямо в [onReceive] на главном потоке — тогда инициализация базы снова оказывается на main.
 * Пока [WorkManagerStartup] не готов, broadcast уходит на [WIDGET_BROADCAST_THREAD], ждёт
 * и пересылается этому же ресиверу. goAsync здесь один: повторный goAsync внутри Glance
 * забрал бы уже отданный PendingResult.
 */
abstract class HushboxGlanceAppWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (WorkManagerStartup.isReady) {
            super.onReceive(context, intent)
            return
        }
        val pending = goAsync()
        val replay = glanceReplayIntent(intent, context.packageName, javaClass)
        thread(name = WIDGET_BROADCAST_THREAD, isDaemon = true) {
            try {
                WorkManagerStartup.awaitReady()
                context.applicationContext.sendBroadcast(replay)
            } finally {
                pending.finish()
            }
        }
    }
}

internal fun glanceReplayIntent(original: Intent, packageName: String, receiverClass: Class<out BroadcastReceiver>): Intent =
    Intent(original).apply {
        setPackage(packageName)
        component = ComponentName(packageName, receiverClass.name)
    }
