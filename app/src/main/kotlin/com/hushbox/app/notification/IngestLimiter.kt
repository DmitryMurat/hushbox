package com.hushbox.app.notification

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Сколько тяжёлых хвостов posted-пайплайна (persist + extract вложения) могут идти параллельно.
 *  Decide/cancel на пути скрытия шторки этим семафором не ограничены.
 *  `onNotificationRemoved` тоже не ограничен — он дешевле и не декодирует bitmap. */
internal const val INGEST_PARALLELISM = 4

/**
 * Backpressure на тяжёлый хвост [HushboxNotificationListenerService.onNotificationPosted]
 * (SQLCipher upsert + JPEG): всплеск не запускает десятки одновременных записей.
 * Decide и `cancelNotification` выполняются до захвата permit. Сбой одного уведомления
 * глотается локальным try/catch и/или `CoroutineExceptionHandler` на `applicationScope`.
 */
internal class IngestLimiter(permits: Int = INGEST_PARALLELISM) {
    private val semaphore = Semaphore(permits)

    suspend fun <T> withPermit(block: suspend () -> T): T = semaphore.withPermit { block() }
}
