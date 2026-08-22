package com.hushbox.app

import android.app.Application
import android.content.Context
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
        // Debug-сброс онбординга на каждой переустановке временно отключён здесь — см.
        // debug.resetOnboardingOnEachDebugInstall, функция оставлена на будущее, при
        // необходимости снова отладить онбординг верните вызов.
        AppEntryPoint.resolve(this).startBackgroundWork(this)
    }
}
