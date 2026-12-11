package com.hushbox.app

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import com.hushbox.app.data.local.SqlCipherLoadDiagnostics
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.di.AppEntryPoint
import com.hushbox.app.di.WorkManagerStartup
import com.hushbox.app.di.scheduleOnStartupThread
import com.hushbox.app.di.startBackgroundWorkOffCallerThread
import com.hushbox.app.notification.ensureQuietModeQueuedChannel
import com.hushbox.app.notification.ensureSnoozeReminderChannel
import com.hushbox.app.notification.ensureStatusChannel
import com.hushbox.app.notification.wrapContextWithAppLocale
import com.hushbox.app.security.BiometricAvailability
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class HushboxApp : Application(), Configuration.Provider {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(wrapContextWithAppLocale(base))
    }

    override fun getWorkManagerConfiguration(): Configuration = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        // ProcessLifecycleOwner остаётся на главном: его eager-инициализатор в манифесте
        // отрабатывает ещё до onCreate и повторно звать init нельзя (второй ON_CREATE и
        // второй ActivityLifecycleCallbacks). Это дёшево. WorkManager из того же провайдера убран.
        // Каналы (IPC в NotificationManager), dlopen SQLCipher и резолв EntryPoint на главном
        // при холодном старте listener/receiver давали BACKGROUND ANR: к моменту дампа main уже
        // снова в MessageQueue.nativePollOnce, а таймаут набран на onCreate. Всё уходит на
        // hushbox-start; startBackgroundWorkOffCallerThread вызывается с identity-schedule —
        // повторный поток не нужен.
        // Проба биометрии — свой поток: binder не должен стоять ни на main, ни впереди SQLCipher.
        BiometricAvailability.start(this)
        scheduleOnStartupThread {
            WorkManagerStartup.initialize(this@HushboxApp)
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
