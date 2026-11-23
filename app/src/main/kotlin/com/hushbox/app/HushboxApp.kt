package com.hushbox.app

import android.app.Application
import android.content.Context
import com.hushbox.app.data.local.SqlCipherLoadDiagnostics
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.di.AppEntryPoint
import com.hushbox.app.di.scheduleOnStartupThread
import com.hushbox.app.di.startBackgroundWorkOffCallerThread
import com.hushbox.app.notification.ensureQuietModeQueuedChannel
import com.hushbox.app.notification.ensureSnoozeReminderChannel
import com.hushbox.app.notification.ensureStatusChannel
import com.hushbox.app.notification.wrapContextWithAppLocale
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class HushboxApp : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(wrapContextWithAppLocale(base))
    }

    override fun onCreate() {
        super.onCreate()
        // Каналы (IPC в NotificationManager), dlopen SQLCipher и резолв EntryPoint на главном
        // при холодном старте listener/receiver давали BACKGROUND ANR: к моменту дампа main уже
        // снова в MessageQueue.nativePollOnce, а таймаут набран на onCreate. Всё уходит на
        // hushbox-start; startBackgroundWorkOffCallerThread вызывается с identity-schedule —
        // повторный поток не нужен.
        scheduleOnStartupThread {
            ensureStatusChannel(this@HushboxApp)
            ensureSnoozeReminderChannel(this@HushboxApp)
            ensureQuietModeQueuedChannel(this@HushboxApp)
            if (!SqlCipherNative.ensureLoaded(this@HushboxApp)) {
                SqlCipherLoadDiagnostics.report(
                    context = this@HushboxApp,
                    cause = SqlCipherNative.lastFailure
                        ?: UnsatisfiedLinkError("libsqlcipher.so not loaded"),
                    attemptedStrategies = SqlCipherNative.lastAttemptedStrategies,
                )
                return@scheduleOnStartupThread
            }
            // Debug-сброс онбординга на каждой переустановке временно отключён здесь — см.
            // debug.resetOnboardingOnEachDebugInstall, функция оставлена на будущее, при
            // необходимости снова отладить онбординг верните вызов.
            AppEntryPoint.resolve(this@HushboxApp)
                .startBackgroundWorkOffCallerThread(this@HushboxApp) { block -> block() }
        }
    }
}
