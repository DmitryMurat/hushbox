package com.hushbox.app.notification

import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private const val DAY_MS = 24 * 60 * 60 * 1000L

/** Не чаще раза в сутки — прогон на каждый запуск приложения избыточен и не нужен для истории,
 *  которая по умолчанию хранится неделями/месяцами. */
private const val PRUNE_INTERVAL_MS = DAY_MS

/**
 * Ретеншн-политика для `notifications`/`notification_events` (см. [RetentionStore]): без неё
 * обе таблицы растут неограниченно — единственным способом почистить их была ручная кнопка
 * «Очистить все данные» на экране «Настройки». Запускается раз за старт приложения
 * (см. [com.hushbox.app.HushboxApp.onCreate]), но реально удаляет данные не чаще раза в сутки.
 */
@Singleton
class NotificationRetentionRunner @Inject constructor(
    private val repository: NotificationRepository,
    private val retentionStore: RetentionStore,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    fun start() {
        applicationScope.launch { pruneIfDue() }
    }

    /** internal, а не private — юнит-тест прогоняет её напрямую с фиксированным [now], без гонки со start(). */
    internal suspend fun pruneIfDue(now: Long = System.currentTimeMillis()) {
        if (now - retentionStore.lastPruneAt < PRUNE_INTERVAL_MS) return
        val threshold = now - retentionStore.retentionDays.value * DAY_MS
        repository.pruneOlderThan(threshold)
        retentionStore.lastPruneAt = now
    }
}
