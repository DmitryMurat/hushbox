package com.hushbox.app

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import com.hushbox.app.di.AppEntryPoint
import com.hushbox.app.di.startBackgroundWork
import com.hushbox.app.notification.ensureSnoozeReminderChannel
import com.hushbox.app.notification.ensureStatusChannel
import com.hushbox.app.notification.wrapContextWithAppLocale
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class HushboxApp : Application(), Configuration.Provider {

    // Дефолтная auto-инициализация WorkManager отключена в манифесте (см. комментарий там) —
    // без своего Configuration.Provider WorkManager.getInstance() использовал бы WorkerFactory
    // без Hilt-инъекции, и SnoozeCheckWorker не смог бы получить NotificationRepository.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(AppEntryPoint.resolve(this).workerFactory())
            .build()

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(wrapContextWithAppLocale(base))
    }

    override fun onCreate() {
        super.onCreate()
        ensureStatusChannel(this)
        ensureSnoozeReminderChannel(this)
        // Debug-сброс онбординга на каждой переустановке временно отключён здесь — см.
        // debug.resetOnboardingOnEachDebugInstall, функция оставлена на будущее, при
        // необходимости снова отладить онбординг верните вызов.
        AppEntryPoint.resolve(this).startBackgroundWork(this)
    }
}
