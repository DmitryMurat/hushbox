package com.hushbox.app.backup

import android.content.Context
import android.util.Log
import com.hushbox.app.backup.crypto.BackupCrypto
import com.hushbox.app.data.repository.BackupRepository
import com.hushbox.app.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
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
    private val backupCodeStore: BackupCodeStore,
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

    private val _needsRestoreCode = MutableStateFlow<ByteArray?>(null)

    /** Не-null, если [restoreIfNeeded] нашёл зашифрованный снапшот, но расшифровать его локальным
     *  кэшем ключа не удалось (типичный случай — переустановка, см. класс) — значение содержит
     *  сырые байты конверта [BackupCrypto], которые нужно передать в [verifyRestoreCode]. UI
     *  ([com.hushbox.app.ui.MainActivity]) показывает поверх обычной навигации экран ввода кода,
     *  пока это состояние не null. */
    val needsRestoreCode: StateFlow<ByteArray?> = _needsRestoreCode.asStateFlow()

    fun start() {
        applicationScope.launch {
            restoreIfNeeded()
            while (isActive) {
                writeSnapshotIfDue(nowProvider())
                delay(checkIntervalMs)
            }
        }
    }

    /** Читает и по возможности расшифровывает найденный на диске снапшот — конверт [BackupCrypto]
     *  расшифровывается кэшированным локальным ключом [BackupCodeStore.cachedKeyOrNull], который
     *  install-bound (см. класс) и почти никогда не переживает сценарий, ради которого эта функция
     *  вообще вызывается (переустановка). Если ключа в кэше нет, восстановление не пропускается
     *  молча — байты конверта откладываются в [needsRestoreCode], и UI просит пользователя ввести
     *  код (см. [verifyRestoreCode]/[skipRestoreCode]). Старый нешифрованный JSON (до этой версии)
     *  читается как есть, без запроса кода. */
    internal suspend fun restoreIfNeeded() {
        if (backupRepository.hasAnyUserData()) return
        val file = backupSnapshotFile(context)
        if (!file.exists()) return
        val bytes = file.readBytes()
        if (BackupCrypto.isEnvelope(bytes)) {
            val key = backupCodeStore.cachedKeyOrNull()
            if (key == null) {
                _needsRestoreCode.value = bytes
                return
            }
            val json = runCatching { BackupCrypto.decrypt(bytes, key) }.getOrNull() ?: return
            applyPlaintextSnapshot(json)
        } else {
            applyPlaintextSnapshot(bytes)
        }
    }

    /** Пытается расшифровать байты из [needsRestoreCode] введённым [code] — при успехе применяет
     *  снапшот асинхронно в [applicationScope] и сразу сбрасывает [needsRestoreCode] в null (UI не
     *  ждёт завершения применения, как и [com.hushbox.app.ui.BackupViewModel.verifyAndImport]).
     *  false при неверном коде или повреждённых данных — [needsRestoreCode] в этом случае не
     *  меняется, экран остаётся открытым для повторной попытки. */
    fun verifyRestoreCode(code: String): Boolean {
        val bytes = _needsRestoreCode.value ?: return false
        val plaintext = try {
            BackupCrypto.decrypt(bytes, code)
        } catch (e: GeneralSecurityException) {
            return false
        } catch (e: IllegalArgumentException) {
            return false
        }
        _needsRestoreCode.value = null
        applicationScope.launch { applyPlaintextSnapshot(plaintext) }
        return true
    }

    /** Кнопка «Пропустить» на экране запроса кода — сохранённые настройки не восстанавливаются,
     *  приложение стартует «с чистого листа», как если бы снапшота не было вовсе. */
    fun skipRestoreCode() {
        _needsRestoreCode.value = null
    }

    private suspend fun applyPlaintextSnapshot(json: ByteArray) {
        val snapshot = runCatching { BackupSnapshotSerializer.fromJson(String(json, Charsets.UTF_8)) }.getOrNull() ?: return
        backupRepository.applySnapshot(snapshot)
        backupSettingsStore.setLastRestoredSnapshotAt(snapshot.createdAt)
    }

    /** internal, а не private — юнит-тест прогоняет её напрямую с фиксированным [now], без гонки со start(). */
    internal suspend fun writeSnapshotIfDue(now: Long = System.currentTimeMillis()) {
        if (!backupSettingsStore.backupEnabled.value) {
            Log.d(LOG_TAG, "writeSnapshotIfDue: skipped, backup is disabled")
            return
        }
        val intervalHours = backupSettingsStore.intervalHours.value.takeIf { it > BACKUP_INTERVAL_MANUAL } ?: DEFAULT_BACKUP_INTERVAL_HOURS
        val intervalMs = intervalHours * HOUR_MS
        val elapsed = now - backupSettingsStore.lastSnapshotAt.value
        if (elapsed < intervalMs) {
            Log.d(LOG_TAG, "writeSnapshotIfDue: skipped, elapsed=${elapsed}ms < interval=${intervalMs}ms")
            return
        }
        writeSnapshotNow(now)
    }

    /** Публичная — вызывается и из [writeSnapshotIfDue], и напрямую при включении тумблера/выборе
     *  периодичности на экране «Настройки» (игнорирует throttle по интервалу, см.
     *  [com.hushbox.app.ui.BackupViewModel]). Молча ничего не пишет, если код резервного
     *  копирования не задан ([BackupCodeStore.isCodeSet] false) — нечем шифровать. */
    suspend fun writeSnapshotNow(now: Long = System.currentTimeMillis()) {
        val key = backupCodeStore.cachedKeyOrNull() ?: return
        val salt = backupCodeStore.saltOrNull() ?: return
        val snapshot = backupRepository.buildSnapshot(now)
        val plaintext = BackupSnapshotSerializer.toJson(snapshot).toByteArray(Charsets.UTF_8)
        val file = backupSnapshotFile(context)
        file.parentFile?.mkdirs()
        // Пишем во временный файл рядом (та же ФС — гарантия для ATOMIC_MOVE) и переименовываем
        // поверх старого снапшота одной атомарной операцией: если процесс убьют посреди записи,
        // на диске останется либо старый валидный snapshot.json, либо новый, но не битый огрызок.
        val tmpFile = File(file.parentFile, "${file.name}.tmp")
        tmpFile.writeBytes(BackupCrypto.encrypt(plaintext, key, salt))
        Files.move(tmpFile.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        backupSettingsStore.setLastSnapshotAt(now)
        Log.d(LOG_TAG, "writeSnapshotNow: snapshot written, now=$now")
    }

    private companion object {
        const val LOG_TAG = "BackupSnapshotRunner"
    }
}
