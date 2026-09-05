package com.hushbox.app.notification

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import com.hushbox.app.data.local.hushboxRetentionDataStore
import com.hushbox.app.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

private val KEY_RETENTION_DAYS = intPreferencesKey("retention_days")
private val KEY_LAST_PRUNE_AT = longPreferencesKey("last_prune_at")

/** Дефолтный горизонт хранения истории уведомлений/событий — настраивается на экране «Настройки». */
const val DEFAULT_RETENTION_DAYS = 30

/** Доступные варианты в селекторе на экране «Настройки» (см. [SettingsScreen][com.hushbox.app.ui.SettingsScreen]). */
val RETENTION_DAYS_OPTIONS = listOf(7, 14, 30, 90)

/**
 * Горизонт хранения `notifications`/`notification_events` (см. [NotificationRetentionRunner]) —
 * без этого таблицы растут неограниченно, так как единственный способ их почистить раньше был
 * ручной «Очистить все данные». Отдельный DataStore, а не запись в [ProcessingStateStore]:
 * логически не связано с перехватом/языком/автозапуском.
 */
@Singleton
class RetentionStore @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val dataStore = context.hushboxRetentionDataStore
    private val initialPrefs = runBlocking { dataStore.data.first() }

    private val _retentionDays = MutableStateFlow(initialPrefs[KEY_RETENTION_DAYS] ?: DEFAULT_RETENTION_DAYS)
    val retentionDays: StateFlow<Int> = _retentionDays.asStateFlow()

    fun setRetentionDays(days: Int) {
        _retentionDays.value = days
        scope.launch { dataStore.edit { it[KEY_RETENTION_DAYS] = days } }
    }

    /** Момент последнего успешного прогона [NotificationRetentionRunner] — 0, если ещё ни разу не запускался. */
    private var lastPruneAtCache = initialPrefs[KEY_LAST_PRUNE_AT] ?: 0L

    var lastPruneAt: Long
        get() = lastPruneAtCache
        set(value) {
            lastPruneAtCache = value
            scope.launch { dataStore.edit { it[KEY_LAST_PRUNE_AT] = value } }
        }

    /** Перечитывает in-memory StateFlow из DataStore — для изоляции Robolectric-тестов после сброса prefs. */
    internal fun reloadFromDataStore() {
        val prefs = runBlocking { dataStore.data.first() }
        _retentionDays.value = prefs[KEY_RETENTION_DAYS] ?: DEFAULT_RETENTION_DAYS
        lastPruneAtCache = prefs[KEY_LAST_PRUNE_AT] ?: 0L
    }
}
