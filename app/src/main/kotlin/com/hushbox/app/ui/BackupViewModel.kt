package com.hushbox.app.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.backup.BACKUP_INTERVAL_MANUAL
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.backup.BackupSnapshotSerializer
import com.hushbox.app.data.repository.BackupRepository
import com.hushbox.app.notification.HushboxStatusNotifier
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

/** Результат ручного экспорта/импорта снапшота — см. [BackupViewModel.exportSnapshotTo]/[BackupViewModel.importSnapshotFrom]. */
enum class BackupTransferState { IDLE, SUCCESS, ERROR }

/**
 * Резервное копирование состояния (правила/веса/настройки): периодический снапшот и ручной
 * экспорт/импорт через SAF на экране «Настройки». Вынесен из [SettingsViewModel] — раньше был
 * смешан там с глобальными переключателями перехвата, хотя логически с ними не связан.
 */
@HiltViewModel
class BackupViewModel @Inject constructor(
    private val backupSettingsStore: BackupSettingsStore,
    private val backupSnapshotRunner: BackupSnapshotRunner,
    private val backupRepository: BackupRepository,
    private val statusNotifier: HushboxStatusNotifier,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    /** Селектор частоты обновления снапшота на экране «Настройки» — см. [BackupSettingsStore].
     *  Выбор любой периодичности, кроме «Вручную», сразу форсирует снапшот текущим состоянием
     *  (не дожидаясь интервала) — иначе пользователь переключился бы на «Каждые 12 часов» и увидел
     *  «Последний снапшот: никогда» до первого срабатывания. */
    val backupIntervalHours: StateFlow<Int> = backupSettingsStore.intervalHours

    fun setBackupIntervalHours(hours: Int) {
        backupSettingsStore.setIntervalHours(hours)
        if (hours != BACKUP_INTERVAL_MANUAL) {
            viewModelScope.launch {
                backupSnapshotRunner.writeSnapshotNow()
            }
        }
    }

    /** Момент последней записи локального снапшота — 0, если ещё ни разу не создавался. */
    val lastSnapshotAt: StateFlow<Long> = backupSettingsStore.lastSnapshotAt

    /** `createdAt` снапшота, восстановленного при обнаружении свежей установки — 0, если ещё не срабатывало. */
    val lastRestoredSnapshotAt: StateFlow<Long> = backupSettingsStore.lastRestoredSnapshotAt

    private val _exportState = MutableStateFlow(BackupTransferState.IDLE)
    val exportState: StateFlow<BackupTransferState> = _exportState.asStateFlow()

    fun resetExportState() {
        _exportState.value = BackupTransferState.IDLE
    }

    private val _importState = MutableStateFlow(BackupTransferState.IDLE)
    val importState: StateFlow<BackupTransferState> = _importState.asStateFlow()

    fun resetImportState() {
        _importState.value = BackupTransferState.IDLE
    }

    /** Кнопка «Сохранить в файл» — независимая от автоматического [backupSnapshotRunner]
     *  копия снапшота в месте, которое явно выбрал пользователь (SAF), поэтому переживает удаление
     *  приложения гарантированно, а не в зависимости от того, успел ли сработать Android Auto Backup.
     *  При успехе также обновляет [lastSnapshotAt] — с точки зрения пользователя это тоже «снапшот
     *  создан только что», строка под «Частотой резервного копирования» должна это отражать. */
    fun exportSnapshotTo(uri: Uri) {
        viewModelScope.launch {
            _exportState.value = try {
                val now = System.currentTimeMillis()
                val snapshot = backupRepository.buildSnapshot(now)
                val output = context.contentResolver.openOutputStream(uri) ?: throw IOException("openOutputStream returned null for $uri")
                output.use { it.write(BackupSnapshotSerializer.toJson(snapshot).toByteArray(Charsets.UTF_8)) }
                backupSettingsStore.setLastSnapshotAt(now)
                BackupTransferState.SUCCESS
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                BackupTransferState.ERROR
            }
        }
    }

    /** Кнопка «Загрузить из файла» — заменяет текущие правила/веса/настройки данными из
     *  выбранного пользователем файла (после подтверждения в UI). */
    fun importSnapshotFrom(uri: Uri) {
        viewModelScope.launch {
            _importState.value = try {
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException("openInputStream returned null for $uri")
                val bytes = input.use { it.readBytes() }
                val snapshot = BackupSnapshotSerializer.fromJson(String(bytes, Charsets.UTF_8))
                backupRepository.applySnapshot(snapshot)
                statusNotifier.refresh()
                BackupTransferState.SUCCESS
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                BackupTransferState.ERROR
            }
        }
    }
}
