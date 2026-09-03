package com.hushbox.app.notification

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Сколько тяжёлых хвостов posted-пайплайна могут идти параллельно.
 *  `cancelNotification` на пути скрытия шторки семафором не ограничен.
 *  `decide` — тоже, но только пока hide ещё неизвестен ([shouldDecideBeforeLimiter]);
 *  после early-hide/show полный decide идёт уже в хвосте вместе с persist/JPEG.
 *  `onNotificationRemoved` не ограничен — он дешевле и не декодирует bitmap. */
internal const val INGEST_PARALLELISM = 4

/**
 * Полный [NotificationIngestionUseCase.decide] нужен до [IngestLimiter] только когда
 * [NotificationHideFastPath] ещё не знает hide/show — иначе cancel шторки ждал бы очередь persist.
 * Hide и Show: decide уже не влияет на шторку и идёт под семафором.
 */
internal fun shouldDecideBeforeLimiter(fast: NotificationHideFastPath.Outcome): Boolean =
    fast is NotificationHideFastPath.Outcome.Unknown

/**
 * Backpressure на хвост [HushboxNotificationListenerService.onNotificationPosted]
 * (decide после уже известного hide/show + SQLCipher upsert + JPEG): всплеск не запускает
 * десятки одновременных записей. `cancelNotification` — до захвата permit.
 * Сбой одного уведомления глотается локальным try/catch и/или `CoroutineExceptionHandler`
 * на `applicationScope`.
 */
internal class IngestLimiter(permits: Int = INGEST_PARALLELISM) {
    private val semaphore = Semaphore(permits)

    suspend fun <T> withPermit(block: suspend () -> T): T = semaphore.withPermit { block() }
}
