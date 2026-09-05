package com.hushbox.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.QuietModeStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.ui.LastScreenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Scope для прямого создания store в Robolectric-тестах без Hilt. */
fun testApplicationScope(): CoroutineScope =
    CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

fun Context.processingStateStore(scope: CoroutineScope = testApplicationScope()): ProcessingStateStore =
    ProcessingStateStore(this, scope)

fun Context.quietModeStateStore(scope: CoroutineScope = testApplicationScope()): QuietModeStateStore =
    QuietModeStateStore(this, scope)

fun Context.retentionStore(scope: CoroutineScope = testApplicationScope()): RetentionStore =
    RetentionStore(this, scope)

fun Context.backupSettingsStore(scope: CoroutineScope = testApplicationScope()): BackupSettingsStore =
    BackupSettingsStore(this, scope)

fun Context.lastScreenStore(scope: CoroutineScope = testApplicationScope()): LastScreenStore =
    LastScreenStore(this, scope)

/** Дожидается завершения асинхронной записи в DataStore. */
private fun awaitDataStorePersist(read: suspend () -> Preferences) = runBlocking {
    withContext(Dispatchers.IO) {
        delay(150)
        read()
    }
}

/** Дожидается завершения асинхронной записи в DataStore настроек. */
fun Context.flushHushboxSettingsDataStore() {
    awaitDataStorePersist { hushboxSettingsDataStore.data.first() }
}

/** Дожидается завершения асинхронной записи в DataStore ретеншна. */
fun Context.flushHushboxRetentionDataStore() {
    awaitDataStorePersist { hushboxRetentionDataStore.data.first() }
}

/** Дожидается завершения асинхронной записи в DataStore бэкапа. */
fun Context.flushHushboxBackupDataStore() {
    awaitDataStorePersist { hushboxBackupDataStore.data.first() }
}

/** Дожидается завершения асинхронной записи в DataStore навигации. */
fun Context.flushHushboxNavigationStateDataStore() {
    awaitDataStorePersist { hushboxNavigationStateDataStore.data.first() }
}

/** Полный сброс legacy SharedPreferences и DataStore настроек приложения. */
fun Context.resetHushboxSettingsStorage(
    processingStateStore: ProcessingStateStore? = null,
    quietModeStateStore: QuietModeStateStore? = null,
) = runBlocking {
    // Дождаться завершения async-записей из предыдущего теста (scope не отменяется между тестами).
    delay(200)
    getSharedPreferences("hushbox_settings", Context.MODE_PRIVATE).edit().clear().commit()
    hushboxSettingsDataStore.edit { it.clear() }
    processingStateStore?.reloadFromDataStore()
    quietModeStateStore?.reloadFromDataStore()
}

/** Полный сброс legacy SharedPreferences и DataStore ретеншна. */
fun Context.resetHushboxRetentionStorage(
    retentionStore: RetentionStore? = null,
) = runBlocking {
    delay(200)
    getSharedPreferences("hushbox_retention", Context.MODE_PRIVATE).edit().clear().commit()
    hushboxRetentionDataStore.edit { it.clear() }
    retentionStore?.reloadFromDataStore()
}

/** Полный сброс legacy SharedPreferences и DataStore настроек бэкапа. */
fun Context.resetHushboxBackupStorage(
    backupSettingsStore: BackupSettingsStore? = null,
) = runBlocking {
    delay(200)
    getSharedPreferences("hushbox_backup", Context.MODE_PRIVATE).edit().clear().commit()
    hushboxBackupDataStore.edit { it.clear() }
    backupSettingsStore?.reloadFromDataStore()
}

/** Полный сброс legacy SharedPreferences и DataStore навигационного состояния. */
fun Context.resetHushboxNavigationStateStorage(
    lastScreenStore: LastScreenStore? = null,
) = runBlocking {
    getSharedPreferences("hushbox_navigation_state", Context.MODE_PRIVATE).edit().clear().commit()
    hushboxNavigationStateDataStore.edit { it.clear() }
    lastScreenStore?.reloadFromDataStore()
}
