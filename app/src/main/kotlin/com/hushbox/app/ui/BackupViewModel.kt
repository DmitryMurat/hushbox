package com.hushbox.app.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.backup.BackupCodeStore
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.backup.BackupSnapshotSerializer
import com.hushbox.app.backup.DEFAULT_BACKUP_INTERVAL_HOURS
import com.hushbox.app.backup.backupSnapshotFile
import com.hushbox.app.backup.crypto.BackupCrypto
import com.hushbox.app.data.repository.BackupRepository
import com.hushbox.app.notification.HushboxStatusNotifier
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

/**
 * Резервное копирование состояния (правила/веса/настройки): периодический снапшот и ручной
 * экспорт/импорт через SAF на экране «Настройки». Вынесен из [SettingsViewModel] — раньше был
 * смешан там с глобальными переключателями перехвата, хотя логически с ними не связан.
 *
 * Снапшот на диске и файл ручного экспорта всегда зашифрованы кодом резервного копирования (см.
 * [BackupCodeStore]/[BackupCrypto]) — plaintext JSON на чтении больше не принимается.
 */
@HiltViewModel
class BackupViewModel @Inject constructor(
    private val backupSettingsStore: BackupSettingsStore,
    private val backupCodeStore: BackupCodeStore,
    private val backupSnapshotRunner: BackupSnapshotRunner,
    private val backupRepository: BackupRepository,
    private val statusNotifier: HushboxStatusNotifier,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    /** Тумблер «Резервная копия» на экране «Настройки». */
    val backupEnabled: StateFlow<Boolean> = backupSettingsStore.backupEnabled

    fun isBackupCodeSet(): Boolean = backupCodeStore.isCodeSet()

    /** Задаёт/меняет код резервного копирования — старый код для этого вводить не нужно,
     *  пользователь уже авторизован в приложении (см. [SetupPinScreen] на экране «Настройки»). */
    suspend fun setBackupCode(code: String) {
        backupCodeStore.setCode(code)
    }

    /** Включение тумблера сразу форсирует свежий снапшот текущим состоянием (не дожидаясь
     *  интервала) — иначе пользователь включил бы копирование и увидел «Последняя копия: никогда»
     *  до первого срабатывания. Выключение останавливает периодическую запись и удаляет локальный
     *  снапшот с диска (офлайн-перебор 8-значного кода не должен цепляться к лежащему файлу). */
    fun setBackupEnabled(enabled: Boolean) {
        if (enabled && backupSettingsStore.intervalHours.value <= 0) {
            backupSettingsStore.setIntervalHours(DEFAULT_BACKUP_INTERVAL_HOURS)
        }
        backupSettingsStore.setBackupEnabled(enabled)
        if (enabled) {
            viewModelScope.launch { backupSnapshotRunner.writeSnapshotNow() }
        } else {
            backupSnapshotFile(context).delete()
        }
    }

    /** Селектор «Частота копирования» — доступен только при включённом [backupEnabled]. */
    val backupIntervalHours: StateFlow<Int> = backupSettingsStore.intervalHours

    fun setBackupIntervalHours(hours: Int) {
        backupSettingsStore.setIntervalHours(hours)
        viewModelScope.launch { backupSnapshotRunner.writeSnapshotNow() }
    }

    /** Момент последней записи локального снапшота — 0, если ещё ни разу не создавался. */
    val lastSnapshotAt: StateFlow<Long> = backupSettingsStore.lastSnapshotAt

    /** `createdAt` снапшота, восстановленного при обнаружении свежей установки — 0, если ещё не срабатывало. */
    val lastRestoredSnapshotAt: StateFlow<Long> = backupSettingsStore.lastRestoredSnapshotAt

    private val _exportState = MutableStateFlow(AsyncOpState.IDLE)
    val exportState: StateFlow<AsyncOpState> = _exportState.asStateFlow()

    fun resetExportState() {
        _exportState.value = AsyncOpState.IDLE
    }

    private val _importState = MutableStateFlow(AsyncOpState.IDLE)
    val importState: StateFlow<AsyncOpState> = _importState.asStateFlow()

    fun resetImportState() {
        _importState.value = AsyncOpState.IDLE
    }

    /** Кнопка «Сохранить» — независимая от автоматического [backupSnapshotRunner] копия снапшота
     *  в месте, которое явно выбрал пользователь (SAF), поэтому переживает удаление приложения
     *  гарантированно, а не в зависимости от того, успел ли сработать Android Auto Backup. Вызывать
     *  только когда [isBackupCodeSet] true — UI сначала предлагает задать код (см.
     *  [SettingsGeneralScreen]). При успехе также обновляет [lastSnapshotAt] — с точки зрения
     *  пользователя это тоже «снапшот создан только что». */
    fun exportSnapshotTo(uri: Uri) {
        viewModelScope.launch {
            _exportState.value = try {
                val key = backupCodeStore.cachedKeyOrNull() ?: throw IllegalStateException("Backup code is not set")
                val salt = backupCodeStore.saltOrNull() ?: throw IllegalStateException("Backup code is not set")
                val now = System.currentTimeMillis()
                val snapshot = backupRepository.buildSnapshot(now)
                val plaintext = BackupSnapshotSerializer.toJson(snapshot).toByteArray(Charsets.UTF_8)
                val output = context.contentResolver.openOutputStream(uri) ?: throw IOException("openOutputStream returned null for $uri")
                output.use { it.write(BackupCrypto.encrypt(plaintext, key, salt)) }
                backupSettingsStore.setLastSnapshotAt(now)
                AsyncOpState.SUCCESS
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AsyncOpState.ERROR
            }
        }
    }

    private val _importStep = MutableStateFlow<BackupImportStep>(BackupImportStep.None)

    /** Шаг импорта после того, как пользователь подтвердил намерение (выбрал файл и согласился
     *  заменить текущие настройки) — UI показывает экран ввода кода только когда это
     *  [BackupImportStep.NeedsCode] (файл зашифрован, см. [BackupCrypto.isEnvelope]). */
    val importStep: StateFlow<BackupImportStep> = _importStep.asStateFlow()

    /** Читает выбранный файл: только зашифрованный конверт [BackupCrypto] — иначе ошибка импорта.
     *  При успехе переводит [importStep] в [BackupImportStep.NeedsCode], дальше см. [verifyAndImport]. */
    fun beginImport(uri: Uri) {
        viewModelScope.launch {
            val bytes = try {
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException("openInputStream returned null for $uri")
                input.use { it.readBytes() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _importState.value = AsyncOpState.ERROR
                return@launch
            }

            if (BackupCrypto.isEnvelope(bytes)) {
                _importStep.value = BackupImportStep.NeedsCode(bytes)
            } else {
                _importState.value = AsyncOpState.ERROR
            }
        }
    }

    fun cancelImport() {
        _importStep.value = BackupImportStep.None
    }

    /** `verifyPin` для [VerifyPinScreen] на шаге [BackupImportStep.NeedsCode] — сама попытка
     *  расшифровки [bytes] введённым [code] и есть проверка кода: при успехе снапшот сразу
     *  применяется и [importStep] возвращается в [BackupImportStep.None]. PBKDF2 — на
     *  [Dispatchers.Default]. */
    suspend fun verifyAndImport(bytes: ByteArray, code: String): Boolean {
        val plaintext = try {
            withContext(Dispatchers.Default) { BackupCrypto.decrypt(bytes, code) }
        } catch (e: Exception) {
            return false
        }
        _importStep.value = BackupImportStep.None
        applyImportedJson(plaintext)
        return true
    }

    private fun applyImportedJson(json: ByteArray) {
        val snapshot = try {
            BackupSnapshotSerializer.fromJson(String(json, Charsets.UTF_8))
        } catch (e: Exception) {
            _importState.value = AsyncOpState.ERROR
            return
        }
        viewModelScope.launch {
            _importState.value = try {
                backupRepository.applySnapshot(snapshot)
                statusNotifier.refresh()
                AsyncOpState.SUCCESS
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AsyncOpState.ERROR
            }
        }
    }
}

/** Шаг импорта на экране «Настройки» — см. [BackupViewModel.importStep]. */
sealed interface BackupImportStep {
    data object None : BackupImportStep
    class NeedsCode(val bytes: ByteArray) : BackupImportStep
}
