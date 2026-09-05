package com.hushbox.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore

private const val LEGACY_SETTINGS_PREFS = "hushbox_settings"
private const val LEGACY_RETENTION_PREFS = "hushbox_retention"
private const val LEGACY_BACKUP_PREFS = "hushbox_backup"
private const val LEGACY_NAVIGATION_STATE_PREFS = "hushbox_navigation_state"

/**
 * Общий DataStore настроек приложения — один экземпляр на [Context] через delegate
 * [preferencesDataStore]. Имя файла совпадает с legacy SharedPreferences, миграция через
 * [SharedPreferencesMigration]. Используют [com.hushbox.app.notification.ProcessingStateStore],
 * [com.hushbox.app.notification.QuietModeStateStore] и [wrapContextWithAppLocale].
 */
val Context.hushboxSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = LEGACY_SETTINGS_PREFS,
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, LEGACY_SETTINGS_PREFS))
    },
)

/** DataStore горизонта хранения истории — legacy `hushbox_retention`. */
val Context.hushboxRetentionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = LEGACY_RETENTION_PREFS,
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, LEGACY_RETENTION_PREFS))
    },
)

/** DataStore настроек локального бэкапа — legacy `hushbox_backup`. */
val Context.hushboxBackupDataStore: DataStore<Preferences> by preferencesDataStore(
    name = LEGACY_BACKUP_PREFS,
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, LEGACY_BACKUP_PREFS))
    },
)

/** DataStore последнего экрана/вкладки — legacy `hushbox_navigation_state`. */
val Context.hushboxNavigationStateDataStore: DataStore<Preferences> by preferencesDataStore(
    name = LEGACY_NAVIGATION_STATE_PREFS,
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, LEGACY_NAVIGATION_STATE_PREFS))
    },
)
