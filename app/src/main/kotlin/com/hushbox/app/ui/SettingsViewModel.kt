package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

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

    /** Тумблер «Автоматическое резервное копирование» на экране «Настройки» — см. [BackupSettingsStore]. */
    val backupEnabled: StateFlow<Boolean> = backupSettingsStore.enabled

    fun setBackupEnabled(enabled: Boolean) {
        backupSettingsStore.setEnabled(enabled)
    }

    /** Селектор частоты обновления снапшота на экране «Настройки» — см. [BackupSettingsStore]. */
    val backupIntervalHours: StateFlow<Int> = backupSettingsStore.intervalHours

    fun setBackupIntervalHours(hours: Int) {
        backupSettingsStore.setIntervalHours(hours)
    }

    /** Момент последней записи локального снапшота — 0, если ещё ни разу не создавался. */
    val lastSnapshotAt: StateFlow<Long> = backupSettingsStore.lastSnapshotAt

    /** `createdAt` снапшота, восстановленного при обнаружении свежей установки — 0, если ещё не срабатывало. */
    val lastRestoredSnapshotAt: StateFlow<Long> = backupSettingsStore.lastRestoredSnapshotAt

    /** Кнопка «Создать снапшот сейчас» на экране «Настройки» — игнорирует throttle по интервалу. */
    fun createSnapshotNow() {
        viewModelScope.launch {
            backupSnapshotRunner.writeSnapshotNow()
        }
    }
}
