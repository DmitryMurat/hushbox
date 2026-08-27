package com.hushbox.app.notification

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Сколько posted-пайплайнов (гейт + extract + decide + persist) могут идти параллельно.
 *  `onNotificationRemoved` не ограничен — он дешевле и не декодирует bitmap. */
internal const val INGEST_PARALLELISM = 4

/**
 * Backpressure на [HushboxNotificationListenerService.onNotificationPosted]: всплеск
 * (групповой чат, синхронизация почты) не запускает десятки одновременных IO-пайплайнов
 * на SQLCipher и PackageManager. Сбой одного уведомления по-прежнему глотается
 * `CoroutineExceptionHandler` на `applicationScope`.
 */
internal class IngestLimiter(permits: Int = INGEST_PARALLELISM) {
    private val semaphore = Semaphore(permits)

    suspend fun <T> withPermit(block: suspend () -> T): T = semaphore.withPermit { block() }
}
