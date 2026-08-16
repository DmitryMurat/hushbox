package com.hushbox.app.di

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.hushbox.app.notification.SnoozeCheckWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val SNOOZE_CHECK_WORK_NAME = "snooze_check"

/**
 * Регистрирует периодический прогон [SnoozeCheckWorker] — 15 минут - минимальный интервал,
 * который допускает WorkManager для PeriodicWorkRequest. Точность "плюс-минус" до 15 минут (в
 * т.ч. из-за Doze) приемлема: пользователь откладывает уведомление на конкретный час, а не на
 * секунду. KEEP, а не REPLACE — повторный вызов start() (например, на каждый холодный старт
 * приложения) не должен сбрасывать уже тикающий таймер существующей задачи.
 */
@Singleton
class SnoozeWorkScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun start() {
        val request = PeriodicWorkRequestBuilder<SnoozeCheckWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            SNOOZE_CHECK_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}
