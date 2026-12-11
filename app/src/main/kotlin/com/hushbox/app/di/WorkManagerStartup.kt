package com.hushbox.app.di

import android.content.Context
import android.os.Looper
import android.util.Log
import androidx.work.WorkManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private const val LOG_TAG = "WorkManagerStartup"

/**
 * WorkManager без [androidx.work.WorkManagerInitializer]: первый [WorkManager.getInstance]
 * синхронно открывает базу на том потоке, который его вызвал. Делаем это на `hushbox-start`,
 * а не на главном в ContentProvider.
 *
 * [HushboxApp] реализует `Configuration.Provider`, поэтому getInstance умеет инициализироваться
 * сам. Повторный вызов после этого — дешёвый поиск синглтона.
 */
internal object WorkManagerStartup {
    private val started = AtomicBoolean(false)
    private val ready = AtomicBoolean(false)
    private val generation = AtomicInteger()
    private val latch = AtomicReference(CountDownLatch(1))

    val isReady: Boolean get() = ready.get()

    fun initialize(
        context: Context,
        getInstance: (Context) -> Unit = { WorkManager.getInstance(it) },
    ) {
        if (!started.compareAndSet(false, true)) {
            if (ready.get()) return
            awaitReady()
            return
        }
        val gen = generation.get()
        val gate = latch.get()
        try {
            getInstance(context.applicationContext)
        } catch (t: Throwable) {
            // Иначе ресивер виджета будет вечно ждать и пересылать broadcast по кругу.
            Log.e(LOG_TAG, "WorkManager init failed; Glance will retry on next getInstance()", t)
        } finally {
            if (generation.get() == gen) {
                ready.set(true)
                gate.countDown()
            }
        }
    }

    /**
     * Ждать с главного потока нельзя: пока hushbox-start открывает базу, main получит ANR.
     * Вызывающий уходит на свой фон (см. HushboxGlanceAppWidgetReceiver).
     */
    fun awaitReady() {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "WorkManagerStartup.awaitReady() on the main thread"
        }
        if (ready.get()) return
        latch.get().await()
    }

    internal fun resetForTesting() {
        generation.incrementAndGet()
        started.set(false)
        ready.set(false)
        latch.set(CountDownLatch(1))
    }
}
