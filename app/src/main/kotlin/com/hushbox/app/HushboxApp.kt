package com.hushbox.app

import android.app.Application
import android.content.Context
import com.hushbox.app.data.local.SqlCipherLoadDiagnostics
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.di.AppEntryPoint
import com.hushbox.app.di.startBackgroundWork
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
        ensureStatusChannel(this)
        ensureSnoozeReminderChannel(this)
        ensureQuietModeQueuedChannel(this)
        if (!SqlCipherNative.ensureLoaded(this)) {
            SqlCipherLoadDiagnostics.report(
                context = this,
                cause = SqlCipherNative.lastFailure ?: UnsatisfiedLinkError("libsqlcipher.so not loaded"),
                attemptedStrategies = SqlCipherNative.lastAttemptedStrategies,
            )
            return
        }
        // Debug-сброс онбординга на каждой переустановке временно отключён здесь — см.
        // debug.resetOnboardingOnEachDebugInstall, функция оставлена на будущее, при
        // необходимости снова отладить онбординг верните вызов.
        // startBackgroundWork сам уходит с главного потока до резолва applicationScope().
        AppEntryPoint.resolve(this).startBackgroundWork(this)
    }
}
