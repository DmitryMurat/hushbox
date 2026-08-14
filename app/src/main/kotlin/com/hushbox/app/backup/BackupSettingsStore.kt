package com.hushbox.app.backup

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

private const val PREFS_NAME = "hushbox_backup"
private const val KEY_ENABLED = "enabled"
private const val KEY_INTERVAL_HOURS = "interval_hours"
private const val KEY_LAST_SNAPSHOT_AT = "last_snapshot_at"
private const val KEY_LAST_RESTORED_SNAPSHOT_AT = "last_restored_snapshot_at"

/** Дефолтный интервал обновления локального снапшота (см. [BackupSnapshotRunner]) — настраивается
 *  на экране «Настройки». */
const val DEFAULT_BACKUP_INTERVAL_HOURS = 24

/** Доступные варианты в селекторе на экране «Настройки»: 3ч/6ч/12ч/сутки/3 суток/7 суток. */
val BACKUP_INTERVAL_HOURS_OPTIONS = listOf(3, 6, 12, 24, 72, 168)

/**
 * Настройки автоматического бэкапа — отдельный файл SharedPreferences, а не запись в
 * [com.hushbox.app.notification.ProcessingStateStore]: логически не связано с перехватом/языком.
 * Ни одно из полей не исключено из Android Auto Backup — `enabled`/`intervalHours` это обычные
 * пользовательские настройки, которым уместно переноситься вместе с остальными; таймстампы
 * `lastSnapshotAt`/`lastRestoredSnapshotAt` при случайном переносе со старой установки в худшем
 * случае один раз отложат следующую запись снапшота — не проблема (см. [BackupSnapshotRunner]).
 */
@Singleton
class BackupSettingsStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, value) }
        _enabled.value = value
    }

    private val _intervalHours = MutableStateFlow(prefs.getInt(KEY_INTERVAL_HOURS, DEFAULT_BACKUP_INTERVAL_HOURS))
    val intervalHours: StateFlow<Int> = _intervalHours.asStateFlow()

    fun setIntervalHours(hours: Int) {
        prefs.edit { putInt(KEY_INTERVAL_HOURS, hours) }
        _intervalHours.value = hours
    }

    /** Момент последней успешной записи локального снапшота [BackupSnapshotRunner] — 0, если ещё
     *  ни разу не запускался. Отображается на экране «Настройки». */
    private val _lastSnapshotAt = MutableStateFlow(prefs.getLong(KEY_LAST_SNAPSHOT_AT, 0L))
    val lastSnapshotAt: StateFlow<Long> = _lastSnapshotAt.asStateFlow()

    fun setLastSnapshotAt(value: Long) {
        prefs.edit { putLong(KEY_LAST_SNAPSHOT_AT, value) }
        _lastSnapshotAt.value = value
    }

    /** `createdAt` последнего снапшота, восстановленного [BackupSnapshotRunner] при обнаружении
     *  свежей установки — 0, если авто-восстановление ещё не срабатывало. Чисто информационное
     *  поле для UI, в решении «восстанавливаться ли» не участвует (см. [BackupRepository.hasAnyUserData]). */
    private val _lastRestoredSnapshotAt = MutableStateFlow(prefs.getLong(KEY_LAST_RESTORED_SNAPSHOT_AT, 0L))
    val lastRestoredSnapshotAt: StateFlow<Long> = _lastRestoredSnapshotAt.asStateFlow()

    fun setLastRestoredSnapshotAt(value: Long) {
        prefs.edit { putLong(KEY_LAST_RESTORED_SNAPSHOT_AT, value) }
        _lastRestoredSnapshotAt.value = value
    }
}
