package com.hushbox.app.notification

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

private const val PREFS_NAME = "hushbox_settings"
private const val KEY_PROCESSING_ENABLED = "processing_enabled"

/**
 * Глобальный флаг перехвата уведомлений (боковое меню, шарик у названия) — обычный
 * SharedPreferences, а не Room-таблица: значение единственное, без связей с остальными данными,
 * читается синхронно на каждое системное уведомление в NotificationListenerService.
 */
@Singleton
class ProcessingStateStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_PROCESSING_ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_PROCESSING_ENABLED, value) }
        _enabled.value = value
    }
}
