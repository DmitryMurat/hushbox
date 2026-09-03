package com.hushbox.app.notification

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

private const val PREFS_NAME = "hushbox_retention"
private const val KEY_RETENTION_DAYS = "retention_days"
private const val KEY_LAST_PRUNE_AT = "last_prune_at"

/** Дефолтный горизонт хранения истории уведомлений/событий — настраивается на экране «Настройки». */
const val DEFAULT_RETENTION_DAYS = 30

/** Доступные варианты в селекторе на экране «Настройки» (см. [SettingsScreen][com.hushbox.app.ui.SettingsScreen]). */
val RETENTION_DAYS_OPTIONS = listOf(7, 14, 30, 90)

/**
 * Горизонт хранения `notifications`/`notification_events` (см. [NotificationRetentionRunner]) —
 * без этого таблицы растут неограниченно, так как единственный способ их почистить раньше был
 * ручной «Очистить все данные». Отдельный файл SharedPreferences, а не запись в
 * [ProcessingStateStore]: логически не связано с перехватом/языком/автозапуском.
 */
@Singleton
class RetentionStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _retentionDays = MutableStateFlow(prefs.getInt(KEY_RETENTION_DAYS, DEFAULT_RETENTION_DAYS))
    val retentionDays: StateFlow<Int> = _retentionDays.asStateFlow()

    fun setRetentionDays(days: Int) {
        prefs.edit { putInt(KEY_RETENTION_DAYS, days) }
        _retentionDays.value = days
    }

    /** Момент последнего успешного прогона [NotificationRetentionRunner] — 0, если ещё ни разу не запускался. */
    var lastPruneAt: Long
        get() = prefs.getLong(KEY_LAST_PRUNE_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_LAST_PRUNE_AT, value) }
}
