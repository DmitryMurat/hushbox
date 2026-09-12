package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.HideDecisionCacheInvalidator
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.QuietModeStateStore
import com.hushbox.app.notification.RetentionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Глобальные переключатели перехвата и параметры приложения (экран «Настройки», а также
 * шарик состояния перехвата в TopAppBar). Списки уведомлений — в [NotificationFeedViewModel].
 * Резервное копирование (снапшоты, экспорт/импорт) — в [BackupViewModel].
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val processingStateStore: ProcessingStateStore,
    private val quietModeStateStore: QuietModeStateStore,
    private val retentionStore: RetentionStore,
    private val repository: NotificationRepository,
    private val statusNotifier: HushboxStatusNotifier,
    private val hideCacheInvalidator: HideDecisionCacheInvalidator,
) : ViewModel() {

    /** Глобальный флаг перехвата уведомлений — зелёный/красный шарик в правом верхнем углу. */
    val processingEnabled: StateFlow<Boolean> = processingStateStore.enabled

    fun setProcessingEnabled(enabled: Boolean) {
        processingStateStore.setEnabled(enabled)
        quietModeStateStore.syncManualWithScheduleIfActive()
    }

    /** Переключатель «Обработка правил» на экране «Настройки» — показывать ли уведомления из
     * белого и чёрного списков (см. [com.hushbox.app.data.local.AppRuleEntity]/
     * [com.hushbox.app.data.local.RuleKind]) в «Истории». */
    val processRuleNotifications: StateFlow<Boolean> = processingStateStore.processRuleNotifications

    fun setProcessRuleNotifications(enabled: Boolean) {
        processingStateStore.setProcessRuleNotifications(enabled)
    }

    /** Переключатель «Обработка SMS» — независимые веса по отправителям Messages. */
    val smsProcessingEnabled: StateFlow<Boolean> = processingStateStore.smsProcessingEnabled

    fun setSmsProcessingEnabled(enabled: Boolean) {
        processingStateStore.setSmsProcessingEnabled(enabled)
        // Soft↔hard SMS меняет hide-политику — сбрасываем весь кэш hide.
        hideCacheInvalidator.invalidateAll()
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

    /** Переключатель темы на экране «Настройки» — см. [ProcessingStateStore.setAppTheme]. */
    val appTheme: StateFlow<String> = processingStateStore.appTheme

    fun setAppTheme(theme: String) {
        processingStateStore.setAppTheme(theme)
    }

    /** Глобальный диалог exact-alarm после фонового fallback / отзыва разрешения. */
    val exactAlarmPermissionNeeded: StateFlow<Boolean> = processingStateStore.exactAlarmPermissionNeeded

    fun dismissExactAlarmPermissionPrompt() {
        processingStateStore.dismissExactAlarmPermissionPrompt()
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
