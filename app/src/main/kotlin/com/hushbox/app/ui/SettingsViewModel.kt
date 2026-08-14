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
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

/** Результат ручного экспорта/импорта снапшота — см. [SettingsViewModel.exportState]/[SettingsViewModel.importState]. */
enum class BackupTransferState { IDLE, SUCCESS, ERROR }

/**
 * Глобальные переключатели перехвата и параметры приложения (экран «Настройки», а также
 * шарик состояния перехвата в боковом меню). Списки уведомлений — в [NotificationFeedViewModel].
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val processingStateStore: ProcessingStateStore,
    private val retentionStore: RetentionStore,
    private val repository: NotificationRepository,
    private val statusNotifier: HushboxStatusNotifier,
    private val backupSettingsStore: BackupSettingsStore,
    private val backupSnapshotRunner: BackupSnapshotRunner,
    private val backupRepository: BackupRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    /** Глобальный флаг перехвата уведомлений — шарик у названия приложения в боковом меню. */
    val processingEnabled: StateFlow<Boolean> = processingStateStore.enabled

    fun setProcessingEnabled(enabled: Boolean) {
        processingStateStore.setEnabled(enabled)
    }

    /** Переключатель на экране «Настройки» — показывать ли уже прочитанные уведомления по
     * умолчанию на главном экране (см. [com.hushbox.app.ui.HomeTabsScreen]). */
    val showReadNotifications: StateFlow<Boolean> = processingStateStore.showReadNotifications

    fun setShowReadNotifications(enabled: Boolean) {
        processingStateStore.setShowReadNotifications(enabled)
    }

    /** Переключатель «Обработка правил» на экране «Настройки» — показывать ли уведомления из
     * белого и чёрного списков (см. [com.hushbox.app.data.local.AppRuleEntity]/
     * [com.hushbox.app.data.local.AppBlacklistRuleEntity]) в «Истории». */
    val processRuleNotifications: StateFlow<Boolean> = processingStateStore.processRuleNotifications

    fun setProcessRuleNotifications(enabled: Boolean) {
        processingStateStore.setProcessRuleNotifications(enabled)
    }

    /** Переключатель на экране «Настройки» — автозапуск приложения при включении телефона. */
    val autostartEnabled: StateFlow<Boolean> = processingStateStore.autostartEnabled

    fun setAutostartEnabled(enabled: Boolean) {
        processingStateStore.setAutostartEnabled(enabled)
    }

    /** Переключатель языка на экране «Настройки» — см. [ProcessingStateStore.setAppLanguage]. */
    val appLanguage: StateFlow<String> = processingStateStore.appLanguage

    fun setAppLanguage(language: String) {
        processingStateStore.setAppLanguage(language)
    }

    /** Селектор горизонта хранения истории на экране «Настройки» — см. [RetentionStore]. */
    val retentionDays: StateFlow<Int> = retentionStore.retentionDays

    fun setRetentionDays(days: Int) {
        retentionStore.setRetentionDays(days)
    }

    /**
     * Кнопка «Очистить все данные» на экране «Настройки»: стирает все обработанные уведомления
     * (и их признаки/историю) и сбрасывает выученную персонализацию (affinity, веса классификатора).
     * После очистки принудительно перестраивает сводку в шторке — иначе она показывала бы старые
     * счётчики до следующего изменения в [repository.observeAll], на которое подписан [statusNotifier].
     */
    fun clearAllData() {
        viewModelScope.launch {
            repository.clearAllData()
            statusNotifier.refresh()
        }
    }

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

    /** Кнопка «Сохранить снапшот в файл» — независимая от автоматического [backupSnapshotRunner]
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

    /** Кнопка «Загрузить снапшот из файла» — заменяет текущие правила/веса/настройки данными из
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
