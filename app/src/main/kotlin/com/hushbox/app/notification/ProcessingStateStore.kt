package com.hushbox.app.notification

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.edit
import com.hushbox.app.boot.BootCompletedReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

private const val PREFS_NAME = "hushbox_settings"
private const val KEY_PROCESSING_ENABLED = "processing_enabled"
private const val KEY_CRITICAL_APPS_PROCESSING_ENABLED = "critical_apps_processing_enabled"
private const val KEY_WHITELIST_PROCESSING_ENABLED = "whitelist_processing_enabled"
private const val KEY_AUTOSTART_ENABLED = "autostart_enabled"

/**
 * Глобальный флаг перехвата уведомлений (боковое меню, шарик у названия) — обычный
 * SharedPreferences, а не Room-таблица: значение единственное, без связей с остальными данными,
 * читается синхронно на каждое системное уведомление в NotificationListenerService.
 */
@Singleton
class ProcessingStateStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_PROCESSING_ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_PROCESSING_ENABLED, value) }
        _enabled.value = value
    }

    // По умолчанию выключено: пока пользователь явно не включит, уведомления от критичных
    // приложений (часы/календари/SMS, см. data.local.CriticalPackageEntity) вообще не должны
    // попадать в Hushbox.
    private val _criticalAppsProcessingEnabled =
        MutableStateFlow(prefs.getBoolean(KEY_CRITICAL_APPS_PROCESSING_ENABLED, false))
    val criticalAppsProcessingEnabled: StateFlow<Boolean> = _criticalAppsProcessingEnabled.asStateFlow()

    fun setCriticalAppsProcessingEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_CRITICAL_APPS_PROCESSING_ENABLED, value) }
        _criticalAppsProcessingEnabled.value = value
    }

    // По умолчанию выключено: пока пользователь явно не включит, уведомления от приложений из
    // белого списка (см. data.local.AppRuleEntity) не форсируются в IMPORTANT правилом, а
    // пропускаются приложением целиком — как и для критичных приложений выше.
    private val _whitelistProcessingEnabled =
        MutableStateFlow(prefs.getBoolean(KEY_WHITELIST_PROCESSING_ENABLED, false))
    val whitelistProcessingEnabled: StateFlow<Boolean> = _whitelistProcessingEnabled.asStateFlow()

    fun setWhitelistProcessingEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_WHITELIST_PROCESSING_ENABLED, value) }
        _whitelistProcessingEnabled.value = value
    }

    // Тумблер "Автозапуск" на экране Настроек. По умолчанию выключено, как и сам BootCompletedReceiver
    // в манифесте — состояние компонента синхронизируется при каждом запуске (см. init), т.к.
    // переустановка приложения сбрасывает android:enabled компонента к значению из манифеста,
    // даже если SharedPreferences были восстановлены через backup.
    private val _autostartEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTOSTART_ENABLED, false))
    val autostartEnabled: StateFlow<Boolean> = _autostartEnabled.asStateFlow()

    init {
        applyAutostartComponentState(_autostartEnabled.value)
    }

    fun setAutostartEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_AUTOSTART_ENABLED, value) }
        _autostartEnabled.value = value
        applyAutostartComponentState(value)
    }

    private fun applyAutostartComponentState(enabled: Boolean) {
        val receiver = ComponentName(context, BootCompletedReceiver::class.java)
        context.packageManager.setComponentEnabledSetting(
            receiver,
            if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            },
            PackageManager.DONT_KILL_APP,
        )
    }
}
