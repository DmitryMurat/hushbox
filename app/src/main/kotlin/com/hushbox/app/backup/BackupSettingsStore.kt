package com.hushbox.app.backup

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import com.hushbox.app.data.local.hushboxBackupDataStore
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

private val KEY_INTERVAL_HOURS = intPreferencesKey("interval_hours")
private val KEY_BACKUP_ENABLED = booleanPreferencesKey("backup_enabled")
private val KEY_LAST_SNAPSHOT_AT = longPreferencesKey("last_snapshot_at")
private val KEY_LAST_RESTORED_SNAPSHOT_AT = longPreferencesKey("last_restored_snapshot_at")

/** Дефолтный интервал обновления локального снапшота (см. [BackupSnapshotRunner]) — настраивается
 *  на экране «Настройки». */
const val DEFAULT_BACKUP_INTERVAL_HOURS = 12

/** Легаси-сентинел [BackupSettingsStore.intervalHours] — раньше означал «автообновление выключено,
 *  снапшот только вручную» и был отдельным пунктом «Вручную» в селекторе. Теперь за включение/
 *  выключение автообновления отвечает [BackupSettingsStore.backupEnabled] (тумблер «Резервная
 *  копия» на экране «Настройки»), а «Вручную» из селектора частоты убран — константа осталась
 *  только для чтения старых сохранённых значений (см. [BackupSnapshotRunner.writeSnapshotIfDue]). */
const val BACKUP_INTERVAL_MANUAL = 0

/** Доступные варианты в селекторе «Частота копирования» на экране «Настройки»: 3ч/6ч/12ч/сутки/3
 *  суток/7 суток. Пункт доступен только при включённом [BackupSettingsStore.backupEnabled]. */
val BACKUP_INTERVAL_HOURS_OPTIONS = listOf(3, 6, 12, 24, 72, 168)

/**
 * Настройки автоматического бэкапа — отдельный DataStore, а не запись в
 * [com.hushbox.app.notification.ProcessingStateStore]: логически не связано с перехватом/языком.
 * Ни одно из полей не исключено из Android Auto Backup — `intervalHours` это обычная
 * пользовательская настройка, которой уместно переноситься вместе с остальными; таймстампы
 * `lastSnapshotAt`/`lastRestoredSnapshotAt` при случайном переносе со старой установки в худшем
 * случае один раз отложат следующую запись снапшота — не проблема (см. [BackupSnapshotRunner]).
 */
@Singleton
class BackupSettingsStore @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val dataStore = context.hushboxBackupDataStore
    private val initialPrefs = runBlocking { dataStore.data.first() }

    private val _intervalHours = MutableStateFlow(initialPrefs[KEY_INTERVAL_HOURS] ?: DEFAULT_BACKUP_INTERVAL_HOURS)
    val intervalHours: StateFlow<Int> = _intervalHours.asStateFlow()

    fun setIntervalHours(hours: Int) {
        _intervalHours.value = hours
        scope.launch { dataStore.edit { it[KEY_INTERVAL_HOURS] = hours } }
    }

    /** Тумблер «Резервная копия» на экране «Настройки» — выключен по умолчанию. Пока выключен,
     *  [BackupSnapshotRunner] не пишет периодический снапшот и пункт «Частота копирования»
     *  недоступен, даже если [intervalHours] хранит осмысленное значение. */
    private val _backupEnabled = MutableStateFlow(initialPrefs[KEY_BACKUP_ENABLED] ?: false)
    val backupEnabled: StateFlow<Boolean> = _backupEnabled.asStateFlow()

    fun setBackupEnabled(enabled: Boolean) {
        _backupEnabled.value = enabled
        scope.launch { dataStore.edit { it[KEY_BACKUP_ENABLED] = enabled } }
    }

    /** Момент последней успешной записи локального снапшота [BackupSnapshotRunner] — 0, если ещё
     *  ни разу не запускался. Отображается на экране «Настройки». */
    private val _lastSnapshotAt = MutableStateFlow(initialPrefs[KEY_LAST_SNAPSHOT_AT] ?: 0L)
    val lastSnapshotAt: StateFlow<Long> = _lastSnapshotAt.asStateFlow()

    fun setLastSnapshotAt(value: Long) {
        _lastSnapshotAt.value = value
        scope.launch { dataStore.edit { it[KEY_LAST_SNAPSHOT_AT] = value } }
    }

    /** `createdAt` последнего снапшота, восстановленного [BackupSnapshotRunner] при обнаружении
     *  свежей установки — 0, если авто-восстановление ещё не срабатывало. Чисто информационное
     *  поле для UI, в решении «восстанавливаться ли» не участвует (см. [BackupRepository.hasAnyUserData]). */
    private val _lastRestoredSnapshotAt = MutableStateFlow(initialPrefs[KEY_LAST_RESTORED_SNAPSHOT_AT] ?: 0L)
    val lastRestoredSnapshotAt: StateFlow<Long> = _lastRestoredSnapshotAt.asStateFlow()

    fun setLastRestoredSnapshotAt(value: Long) {
        _lastRestoredSnapshotAt.value = value
        scope.launch { dataStore.edit { it[KEY_LAST_RESTORED_SNAPSHOT_AT] = value } }
    }

    /** Перечитывает in-memory StateFlow из DataStore — для изоляции Robolectric-тестов после сброса prefs. */
    internal fun reloadFromDataStore() {
        val prefs = runBlocking { dataStore.data.first() }
        _intervalHours.value = prefs[KEY_INTERVAL_HOURS] ?: DEFAULT_BACKUP_INTERVAL_HOURS
        _backupEnabled.value = prefs[KEY_BACKUP_ENABLED] ?: false
        _lastSnapshotAt.value = prefs[KEY_LAST_SNAPSHOT_AT] ?: 0L
        _lastRestoredSnapshotAt.value = prefs[KEY_LAST_RESTORED_SNAPSHOT_AT] ?: 0L
    }
}
