package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
) : ViewModel() {

    /** Глобальный флаг перехвата уведомлений — шарик у названия приложения в боковом меню. */
    val processingEnabled: StateFlow<Boolean> = processingStateStore.enabled

    fun setProcessingEnabled(enabled: Boolean) {
        processingStateStore.setEnabled(enabled)
    }

    /** Переключатель на экране «Настройки» — обрабатывать ли уведомления из [com.hushbox.app.data.local.CriticalPackageEntity] (часы, календари, SMS). */
    val criticalAppsProcessingEnabled: StateFlow<Boolean> = processingStateStore.criticalAppsProcessingEnabled

    fun setCriticalAppsProcessingEnabled(enabled: Boolean) {
        processingStateStore.setCriticalAppsProcessingEnabled(enabled)
    }

    /** Переключатель на экране «Настройки» — обрабатывать ли уведомления от приложений из
     * белого списка (см. [com.hushbox.app.data.local.AppRuleEntity]). */
    val allowlistProcessingEnabled: StateFlow<Boolean> = processingStateStore.allowlistProcessingEnabled

    fun setAllowlistProcessingEnabled(enabled: Boolean) {
        processingStateStore.setAllowlistProcessingEnabled(enabled)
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
}
