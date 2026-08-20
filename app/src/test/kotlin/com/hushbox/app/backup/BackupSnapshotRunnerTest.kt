package com.hushbox.app.backup

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.repository.BackupRepository
import com.hushbox.app.data.repository.BackupRepositoryImpl
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val HOUR_MS = 60 * 60 * 1000L

@RunWith(RobolectricTestRunner::class)
class BackupSnapshotRunnerTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: BackupRepository
    private lateinit var backupSettingsStore: BackupSettingsStore
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var runner: BackupSnapshotRunner
    private lateinit var context: android.content.Context

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_retention", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_backup", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        backupSettingsStore = BackupSettingsStore(context)
        processingStateStore = ProcessingStateStore(context)
        repository = BackupRepositoryImpl(
            database.appRuleDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            RetentionStore(context),
            processingStateStore,
            backupSettingsStore,
        )
        runner = BackupSnapshotRunner(repository, backupSettingsStore, context, CoroutineScope(SupervisorJob()))
        backupSnapshotFile(context).delete()
    }

    @After
    fun tearDown() {
        database.close()
        backupSnapshotFile(context).delete()
    }

    @Test
    fun `writeSnapshotIfDue writes a file and records lastSnapshotAt when never run before`() = runTest {
        val now = 100 * HOUR_MS

        runner.writeSnapshotIfDue(now)

        assertTrue(backupSnapshotFile(context).exists())
        assertEquals(now, backupSettingsStore.lastSnapshotAt.value)
    }

    @Test
    fun `writeSnapshotIfDue is a no-op when the interval has not elapsed yet`() = runTest {
        val now = 100 * HOUR_MS
        backupSettingsStore.setIntervalHours(24)
        backupSettingsStore.setLastSnapshotAt(now - 1 * HOUR_MS)

        runner.writeSnapshotIfDue(now)

        assertFalse(backupSnapshotFile(context).exists())
    }

    @Test
    fun `writeSnapshotIfDue is a no-op when interval is set to manual`() = runTest {
        val now = 100 * HOUR_MS
        backupSettingsStore.setIntervalHours(BACKUP_INTERVAL_MANUAL)

        runner.writeSnapshotIfDue(now)

        assertFalse(backupSnapshotFile(context).exists())
    }

    @Test
    fun `writeSnapshotNow writes the current whitelist rules to disk`() = runTest {
        database.appRuleDao().upsert(
            AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L),
        )

        runner.writeSnapshotNow(now = 500L)

        val snapshot = BackupSnapshotSerializer.fromJson(backupSnapshotFile(context).readText())
        assertEquals(1, snapshot.whitelistRules.size)
        assertEquals("com.example.app", snapshot.whitelistRules.first().packageName)
    }

    @Test
    fun `start re-checks the interval on every loop tick while the process stays alive`() = runTest {
        backupSettingsStore.setIntervalHours(1)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val loopRunner = BackupSnapshotRunner(repository, backupSettingsStore, context, scope)
        loopRunner.nowProvider = { testScheduler.currentTime }

        loopRunner.start()
        runCurrent()

        // Один запуск на onCreate() отловил бы только этот момент — интервал ещё не истёк.
        assertFalse(backupSnapshotFile(context).exists())

        // Процесс не перезапускается (типичный случай для NotificationListenerService), но цикл
        // сам перепроверяет условие каждые checkIntervalMs — интервал истекает без нового onCreate().
        advanceTimeBy(HOUR_MS)
        runCurrent()
        assertTrue(backupSnapshotFile(context).exists())
        assertEquals(HOUR_MS, backupSettingsStore.lastSnapshotAt.value)

        advanceTimeBy(HOUR_MS)
        runCurrent()
        assertEquals(2 * HOUR_MS, backupSettingsStore.lastSnapshotAt.value)

        scope.cancel()
    }

    @Test
    fun `restoreIfNeeded is a no-op when the database already has user data`() = runTest {
        database.appRuleDao().upsert(
            AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L),
        )
        writeSnapshotFileDirectly(otherPackage = "com.example.other")

        runner.restoreIfNeeded()

        val rules = database.appRuleDao().observeAll(RuleKind.WHITELIST).first()
        assertEquals(listOf("com.example.app"), rules.map { it.packageName })
    }

    @Test
    fun `restoreIfNeeded is a no-op when no snapshot file exists`() = runTest {
        runner.restoreIfNeeded()

        assertFalse(repository.hasAnyUserData())
    }

    @Test
    fun `restoreIfNeeded imports a snapshot found on disk into an empty database`() = runTest {
        // Значения, обратные тем, что запишет writeSnapshotFileDirectly ниже — так assert после
        // restoreIfNeeded подтверждает, что настройки реально перенеслись, а не совпали случайно.
        processingStateStore.setEnabled(false)
        processingStateStore.setAutostartEnabled(true)
        backupSettingsStore.setIntervalHours(3)
        writeSnapshotFileDirectly(otherPackage = "com.example.restored")

        runner.restoreIfNeeded()

        val rules = database.appRuleDao().observeAll(RuleKind.WHITELIST).first()
        assertEquals(listOf("com.example.restored"), rules.map { it.packageName })
        assertEquals(777L, backupSettingsStore.lastRestoredSnapshotAt.value)
        assertEquals("ru", processingStateStore.appLanguage.value)
        assertEquals(true, processingStateStore.enabled.value)
        assertEquals(false, processingStateStore.autostartEnabled.value)
        assertEquals(DEFAULT_BACKUP_INTERVAL_HOURS, backupSettingsStore.intervalHours.value)
    }

    private fun writeSnapshotFileDirectly(otherPackage: String) {
        val snapshot = BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            createdAt = 777L,
            whitelistRules = listOf(
                WhitelistRuleSnapshot(
                    packageName = otherPackage,
                    channelId = "",
                    priority = "IMPORTANT",
                    enabled = true,
                    createdAt = 1L,
                    textPattern = null,
                ),
            ),
            blacklistRules = emptyList(),
            classifierWeights = null,
            classifierWeightsPairs = emptyList(),
            settings = SettingsSnapshot(
                retentionDays = 30,
                processRuleNotifications = true,
                showReadNotifications = false,
                appLanguage = "ru",
                processingEnabled = true,
                autostartEnabled = false,
                backupIntervalHours = DEFAULT_BACKUP_INTERVAL_HOURS,
            ),
        )
        val file = backupSnapshotFile(context)
        file.parentFile?.mkdirs()
        file.writeText(BackupSnapshotSerializer.toJson(snapshot))
    }
}
