package com.hushbox.app.backup

import android.content.Context
import com.hushbox.app.data.repository.BackupRepository
import com.hushbox.app.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val HOUR_MS = 60 * 60 * 1000L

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
 * Делает две вещи за запуск:
 * 1. [restoreIfNeeded] — если в БД нет ни одного пользовательского правила/персонализации
 *    ([BackupRepository.hasAnyUserData]) и на диске лежит снапшот (восстановленный Android Auto
 *    Backup при переустановке — сам файл в БД не входит и не расшифровывается, см. `AppDatabase`),
 *    применяет его. Срабатывает по сути только после переустановки: как только появляется хотя бы
 *    одно правило, условие больше не выполняется.
 * 2. [writeSnapshotIfDue] — если выбран не «Вручную» ([BACKUP_INTERVAL_MANUAL]) и интервал истёк,
 *    перезаписывает снапшот текущим состоянием, чтобы следующий системный Auto Backup подхватил
 *    свежие данные.
 */
@Singleton
class BackupSnapshotRunner @Inject constructor(
    private val backupRepository: BackupRepository,
    private val backupSettingsStore: BackupSettingsStore,
    @ApplicationContext private val context: Context,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    fun start() {
        applicationScope.launch {
            restoreIfNeeded()
            writeSnapshotIfDue()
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
        if (intervalHours == BACKUP_INTERVAL_MANUAL) return
        val intervalMs = intervalHours * HOUR_MS
        if (now - backupSettingsStore.lastSnapshotAt.value < intervalMs) return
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
    }
}
