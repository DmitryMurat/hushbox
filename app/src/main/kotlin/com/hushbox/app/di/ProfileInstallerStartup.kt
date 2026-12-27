package com.hushbox.app.di

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.profileinstaller.ProfileInstaller
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

private const val LOG_TAG = "ProfileInstallerStartup"
internal const val PROFILE_INSTALLER_THREAD = "hushbox-profile"
internal const val PROFILE_INSTALLER_DELAY_MS = 5_000L

/**
 * Замена [androidx.profileinstaller.ProfileInstallerInitializer], отключённому в манифесте.
 *
 * Штатный initializer зовёт `Choreographer.postFrameCallback` ещё в `ContentProvider.onCreate` —
 * в том числе при фоновом холодном старте listener/receiver. На Realme/ColorOS (Android 16)
 * OEM-хук `com.unipnp.frameboost` внутри `Choreographer` синхронно ждёт `HandlerThread.getLooper()`
 * на главном потоке, что в фоновом процессе приводит к BACKGROUND ANR.
 *
 * Запускаем [ProfileInstaller.writeProfile] один раз на процесс только при открытии UI
 * (`MainActivity.onCreate`), через отложенный post на `Looper` (без `Choreographer`) и в отдельном
 * фоновом потоке, чтобы не мешать первым кадрам старта.
 */
internal object ProfileInstallerStartup {
    private val scheduled = AtomicBoolean(false)

    fun schedule(
        context: Context,
        postDelayed: (delayMs: Long, action: () -> Unit) -> Unit = { delayMs, action ->
            Handler(Looper.getMainLooper()).postDelayed(action, delayMs)
        },
        launch: (() -> Unit) -> Unit = { block ->
            thread(name = PROFILE_INSTALLER_THREAD, isDaemon = true, start = true, block = block)
        },
        writeProfile: (Context) -> Unit = { ProfileInstaller.writeProfile(it) },
    ) {
        if (!scheduled.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        postDelayed(PROFILE_INSTALLER_DELAY_MS) {
            launch {
                try {
                    writeProfile(appContext)
                } catch (t: Throwable) {
                    Log.w(LOG_TAG, "Baseline profile install failed", t)
                }
            }
        }
    }

    internal fun resetForTesting() {
        scheduled.set(false)
    }
}
