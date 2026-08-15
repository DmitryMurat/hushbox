package com.hushbox.app.backup

import android.content.Context
import android.util.Log
import com.hushbox.app.data.repository.BackupRepository
import com.hushbox.app.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val HOUR_MS = 60 * 60 * 1000L
private const val MINUTE_MS = 60 * 1000L

/** Период повторной проверки [BackupSnapshotRunner.writeSnapshotIfDue], пока процесс жив — не
 *  привязан к выбранному пользователем интервалу бэкапа, просто держит «отставание» показанного
 *  времени снапшота в разумных пределах. */
private const val CHECK_INTERVAL_MS = 15 * MINUTE_MS

/** Путь снапшота внутри `filesDir` — обычный файл (domain `file`), поэтому по умолчанию участвует
 *  в Android Auto Backup (в `data_extraction_rules.xml`/`backup_rules.xml` исключена только
 *  зашифрованная БД, не файлы вообще). */
internal fun backupSnapshotFile(context: Context): File = File(context.filesDir, "backup/snapshot.json")

/**
 * Self-throttled runner по образцу [com.hushbox.app.notification.NotificationRetentionRunner]:
 * запускается на каждый старт приложения (см. [com.hushbox.app.HushboxApp.onCreate]), но реально
 * работает не чаще заданного пользователем интервала. WorkManager не используется — процесс
 * приложения почти всегда резидентен из-за `NotificationListenerService`, отдельный планировщик
 * не даёт здесь заметного выигрыша ценой новой зависимости.
 *
 * Делает за запуск:
 * 1. [restoreIfNeeded] — если в БД нет ни одного пользовательского правила/персонализации
 *    ([BackupRepository.hasAnyUserData]) и на диске лежит снапшот (восстановленный Android Auto
 *    Backup при переустановке — сам файл в БД не входит и не расшифровывается, см. `AppDatabase`),
 *    применяет его. Срабатывает по сути только после переустановки: как только появляется хотя бы
 *    одно правило, условие больше не выполняется.
 * 2. Дальше держит цикл с проверкой [writeSnapshotIfDue] каждые [CHECK_INTERVAL_MS], пока жив
 *    процесс: одной проверки на `onCreate()` недостаточно, если процесс не перезапускается сутками
 *    (а именно на это и рассчитан отказ от WorkManager) — тогда `lastSnapshotAt` без цикла ни разу
 *    не обновится, хотя интервал давно истёк.
 */
@Singleton
class BackupSnapshotRunner @Inject constructor(
    private val backupRepository: BackupRepository,
    private val backupSettingsStore: BackupSettingsStore,
    @ApplicationContext private val context: Context,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    /** var, а не константа — юнит-тест подменяет на маленький интервал, чтобы не ждать реальные
     *  15 минут при прогоне на виртуальном времени [kotlinx.coroutines.test.TestScope]. */
    internal var checkIntervalMs: Long = CHECK_INTERVAL_MS

    /** var, а не прямой вызов [System.currentTimeMillis] — юнит-тест подменяет на виртуальные часы
     *  тестового диспетчера, чтобы `elapsed`-проверка в [writeSnapshotIfDue] совпадала с виртуальным
     *  временем, на которое сдвигается [delay] ниже. */
    internal var nowProvider: () -> Long = { System.currentTimeMillis() }

    fun start() {
        applicationScope.launch {
            restoreIfNeeded()
            while (isActive) {
                writeSnapshotIfDue(nowProvider())
                delay(checkIntervalMs)
            }
        }
    }

    internal suspend fun restoreIfNeeded() {
        if (backupRepository.hasAnyUserData()) return
        val file = backupSnapshotFile(context)
        if (!file.exists()) return
        val snapshot = runCatching { BackupSnapshotSerializer.fromJson(file.readText()) }.getOrNull() ?: return
        backupRepository.applySnapshot(snapshot)
        backupSettingsStore.setLastRestoredSnapshotAt(snapshot.createdAt)
    }

    /** internal, а не private — юнит-тест прогоняет её напрямую с фиксированным [now], без гонки со start(). */
    internal suspend fun writeSnapshotIfDue(now: Long = System.currentTimeMillis()) {
        val intervalHours = backupSettingsStore.intervalHours.value
        if (intervalHours == BACKUP_INTERVAL_MANUAL) {
            Log.d(LOG_TAG, "writeSnapshotIfDue: skipped, interval is manual")
            return
        }
        val intervalMs = intervalHours * HOUR_MS
        val elapsed = now - backupSettingsStore.lastSnapshotAt.value
        if (elapsed < intervalMs) {
            Log.d(LOG_TAG, "writeSnapshotIfDue: skipped, elapsed=${elapsed}ms < interval=${intervalMs}ms")
            return
        }
        writeSnapshotNow(now)
    }

    /** Публичная — вызывается и из [writeSnapshotIfDue], и напрямую при выборе периодичности на
     *  экране «Настройки» (игнорирует throttle по интервалу, см. [SettingsViewModel.setBackupIntervalHours]). */
    suspend fun writeSnapshotNow(now: Long = System.currentTimeMillis()) {
        val snapshot = backupRepository.buildSnapshot(now)
        val file = backupSnapshotFile(context)
        file.parentFile?.mkdirs()
        file.writeText(BackupSnapshotSerializer.toJson(snapshot))
        backupSettingsStore.setLastSnapshotAt(now)
        Log.d(LOG_TAG, "writeSnapshotNow: snapshot written, now=$now")
    }

    private companion object {
        const val LOG_TAG = "BackupSnapshotRunner"
    }
}
