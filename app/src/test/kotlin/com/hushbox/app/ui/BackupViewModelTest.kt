package com.hushbox.app.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.backup.BACKUP_INTERVAL_MANUAL
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.backup.BackupSnapshot
import com.hushbox.app.backup.BackupSnapshotSerializer
import com.hushbox.app.backup.DEFAULT_BACKUP_INTERVAL_HOURS
import com.hushbox.app.backup.SettingsSnapshot
import com.hushbox.app.backup.WhitelistRuleSnapshot
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.BackupRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Резервное копирование (снапшоты, экспорт/импорт) — вынесено из [SettingsViewModelTest] вместе
 * с [BackupViewModel], раньше это был один тестовый класс на смешанный [SettingsViewModel].
 */
@RunWith(RobolectricTestRunner::class)
class BackupViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var backupSettingsStore: BackupSettingsStore
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var backupRepository: com.hushbox.app.data.repository.BackupRepository
    private lateinit var viewModel: BackupViewModel
    private lateinit var statusNotifierScope: CoroutineScope

    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        val repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            ClassifierFeedbackUseCase(database.notificationDao(), database.notificationEventDao(), database.notificationFeatureDao(), database.appAffinityDao(), database.classifierWeightsDao(), database.classifierWeightsPairDao()),
        )
        val appWhitelistRuleRepository = AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        val criticalPackageRepository = CriticalPackageRepositoryImpl(database.criticalPackageDao())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Робелектрик может переиспользовать один и тот же файл SharedPreferences между тестовыми
        // методами — без явной очистки значение "enabled"/интервал бэкапа протекало бы из предыдущего теста.
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_retention", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_backup", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        processingStateStore = ProcessingStateStore(context)
        val retentionStore = RetentionStore(context)
        statusNotifierScope = CoroutineScope(SupervisorJob())
        val classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
        )
        val statusNotifier = HushboxStatusNotifier(
            context,
            repository,
            classifierDataRepository,
            appWhitelistRuleRepository,
            criticalPackageRepository,
            processingStateStore,
            statusNotifierScope,
        )
        backupSettingsStore = BackupSettingsStore(context)
        backupRepository = BackupRepositoryImpl(
            database.appRuleDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            retentionStore,
            processingStateStore,
            backupSettingsStore,
        )
        val backupSnapshotRunner = BackupSnapshotRunner(backupRepository, backupSettingsStore, context, CoroutineScope(SupervisorJob()))
        viewModel = BackupViewModel(
            backupSettingsStore,
            backupSnapshotRunner,
            backupRepository,
            statusNotifier,
            context,
        )
    }

    @After
    fun tearDown() {
        statusNotifierScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
        database.close()
        com.hushbox.app.backup.backupSnapshotFile(ApplicationProvider.getApplicationContext()).delete()
        Dispatchers.resetMain()
    }

    @Test
    fun `backupIntervalHours defaults to DEFAULT_BACKUP_INTERVAL_HOURS before any value was ever saved`() = runTest(mainDispatcher) {
        assertEquals(DEFAULT_BACKUP_INTERVAL_HOURS, viewModel.backupIntervalHours.first())
    }

    @Test
    fun `setBackupIntervalHours updates backupIntervalHours`() = runTest(mainDispatcher) {
        viewModel.setBackupIntervalHours(72)

        val updated = viewModel.backupIntervalHours.first { it == 72 }
        assertEquals(72, updated)
    }

    @Test
    fun `setBackupIntervalHours to a non-manual value forces an immediate snapshot`() = runTest(mainDispatcher) {
        assertEquals(0L, viewModel.lastSnapshotAt.first())

        viewModel.setBackupIntervalHours(6)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertTrue(viewModel.lastSnapshotAt.first() > 0L)
    }

    @Test
    fun `setBackupIntervalHours to manual does not write a snapshot`() = runTest(mainDispatcher) {
        viewModel.setBackupIntervalHours(BACKUP_INTERVAL_MANUAL)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(0L, viewModel.lastSnapshotAt.first())
    }

    @Test
    fun `exportSnapshotTo writes the current state as JSON to the given uri`() = runTest(mainDispatcher) {
        database.appRuleDao().upsert(
            AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L),
        )
        val file = java.io.File.createTempFile("export-test", ".json")
        file.deleteOnExit()

        viewModel.exportSnapshotTo(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()

        val snapshot = BackupSnapshotSerializer.fromJson(file.readText())
        assertEquals(listOf("com.example.app"), snapshot.whitelistRules.map { it.packageName })
        assertEquals(AsyncOpState.SUCCESS, viewModel.exportState.first())
    }

    @Test
    fun `exportSnapshotTo sets exportState to ERROR when the uri cannot be written`() = runTest(mainDispatcher) {
        val invalidUri = android.net.Uri.fromFile(java.io.File("/nonexistent-dir/does-not-exist.json"))

        viewModel.exportSnapshotTo(invalidUri)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(AsyncOpState.ERROR, viewModel.exportState.first())
        assertEquals(0L, viewModel.lastSnapshotAt.first())
    }

    @Test
    fun `exportSnapshotTo updates lastSnapshotAt on success`() = runTest(mainDispatcher) {
        val file = java.io.File.createTempFile("export-timestamp-test", ".json")
        file.deleteOnExit()
        assertEquals(0L, viewModel.lastSnapshotAt.first())

        viewModel.exportSnapshotTo(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()

        assertTrue(viewModel.lastSnapshotAt.first() > 0L)
    }

    @Test
    fun `resetExportState resets exportState back to IDLE`() = runTest(mainDispatcher) {
        val file = java.io.File.createTempFile("export-reset-test", ".json")
        file.deleteOnExit()
        viewModel.exportSnapshotTo(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()
        assertEquals(AsyncOpState.SUCCESS, viewModel.exportState.first())

        viewModel.resetExportState()

        assertEquals(AsyncOpState.IDLE, viewModel.exportState.first())
    }

    @Test
    fun `importSnapshotFrom applies a snapshot read from the given uri`() = runTest(mainDispatcher) {
        // Значения, обратные тем, что несёт снапшот ниже — так assert после импорта подтверждает,
        // что настройки реально применились через ViewModel, а не совпали случайно с дефолтом.
        processingStateStore.setEnabled(false)
        processingStateStore.setAutostartEnabled(true)
        val snapshot = BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            createdAt = 1L,
            whitelistRules = listOf(
                WhitelistRuleSnapshot(
                    packageName = "com.example.imported",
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
        val file = java.io.File.createTempFile("import-test", ".json")
        file.deleteOnExit()
        file.writeText(BackupSnapshotSerializer.toJson(snapshot))

        viewModel.importSnapshotFrom(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()

        val rules = database.appRuleDao().observeAll(RuleKind.WHITELIST).first()
        assertEquals(listOf("com.example.imported"), rules.map { it.packageName })
        assertEquals(AsyncOpState.SUCCESS, viewModel.importState.first())
        assertEquals("ru", processingStateStore.appLanguage.value)
        assertEquals(true, processingStateStore.enabled.value)
        assertEquals(false, processingStateStore.autostartEnabled.value)
    }

    @Test
    fun `importSnapshotFrom sets importState to ERROR when the file contains invalid JSON`() = runTest(mainDispatcher) {
        val file = java.io.File.createTempFile("import-invalid-test", ".json")
        file.deleteOnExit()
        file.writeText("not valid json")

        viewModel.importSnapshotFrom(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(AsyncOpState.ERROR, viewModel.importState.first())
    }

    @Test
    fun `resetImportState resets importState back to IDLE`() = runTest(mainDispatcher) {
        val file = java.io.File.createTempFile("import-reset-test", ".json")
        file.deleteOnExit()
        file.writeText("not valid json")
        viewModel.importSnapshotFrom(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()
        assertEquals(AsyncOpState.ERROR, viewModel.importState.first())

        viewModel.resetImportState()

        assertEquals(AsyncOpState.IDLE, viewModel.importState.first())
    }
}
