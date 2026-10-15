package com.hushbox.app.ui

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.resetHushboxRetentionStorage
import com.hushbox.app.data.local.resetHushboxBackupStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.quietModeStateStore
import com.hushbox.app.data.local.retentionStore
import com.hushbox.app.data.local.backupSettingsStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.backup.BackupCodeStore
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.FakeBackupCodeStore
import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.backup.BackupSnapshot
import com.hushbox.app.backup.BackupSnapshotSerializer
import com.hushbox.app.backup.DEFAULT_BACKUP_INTERVAL_HOURS
import com.hushbox.app.backup.SettingsSnapshot
import com.hushbox.app.backup.WhitelistRuleSnapshot
import com.hushbox.app.backup.crypto.BackupCrypto
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.repository.AppBlacklistRuleRepositoryImpl
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.BackupRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.widget.NoOpWidgetUpdater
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
import org.junit.Assert.assertFalse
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
    private lateinit var backupCodeStore: BackupCodeStore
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
        val classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
        database.notificationEventDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            database.contentAffinityDao(), database.senderAffinityDao(),
        )
        val repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
        )
        val appWhitelistRuleRepository = AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        val appBlacklistRuleRepository = AppBlacklistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        val criticalPackageRepository = CriticalPackageRepositoryImpl(database.criticalPackageDao())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Робелектрик может переиспользовать один и тот же файл SharedPreferences между тестовыми
        // методами — без явной очистки значение "enabled"/интервал бэкапа протекало бы из предыдущего теста.
        context.resetHushboxSettingsStorage()
        context.resetHushboxRetentionStorage()
        context.resetHushboxBackupStorage()
        context.getSharedPreferences("hushbox_backup_code_store", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        processingStateStore = context.processingStateStore()
        val retentionStore = context.retentionStore()
        statusNotifierScope = CoroutineScope(SupervisorJob())
        val statusNotifier = HushboxStatusNotifier(
            context,
            repository,
            NotificationEnricher(
                classifierDataRepository,
                criticalPackageRepository,
                appWhitelistRuleRepository,
                processingStateStore,
                context,
                CoroutineScope(mainDispatcher),
            ),
            processingStateStore,
            context.quietModeStateStore(),
            NoOpWidgetUpdater,
            statusNotifierScope,
        )
        backupSettingsStore = context.backupSettingsStore()
        backupCodeStore = FakeBackupCodeStore(context)
        backupRepository = BackupRepositoryImpl(
            database.appRuleDao(),
            database.notificationDao(),
            database,
            retentionStore,
            processingStateStore,
            backupSettingsStore,
            com.hushbox.app.widget.WidgetAppearanceStore(context, com.hushbox.app.data.local.testApplicationScope(), NoOpWidgetUpdater),
            appWhitelistRuleRepository,
            appBlacklistRuleRepository,
            classifierDataRepository,
            context,
        )
        val backupSnapshotRunner = BackupSnapshotRunner(backupRepository, backupSettingsStore, backupCodeStore, context, CoroutineScope(SupervisorJob()))
        viewModel = BackupViewModel(
            backupSettingsStore,
            backupCodeStore,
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
    fun `backupIntervalHours defaults to DEFAULT_BACKUP_INTERVAL_HOURS before any value was ever saved`() = runTest {
        assertEquals(DEFAULT_BACKUP_INTERVAL_HOURS, viewModel.backupIntervalHours.first())
    }

    @Test
    fun `setBackupIntervalHours updates backupIntervalHours`() = runTest {
        viewModel.setBackupIntervalHours(72)

        val updated = viewModel.backupIntervalHours.first { it == 72 }
        assertEquals(72, updated)
    }

    @Test
    fun `setBackupIntervalHours forces an immediate snapshot when a backup code is set`() = runTest {
        backupCodeStore.setCode("12345678")
        assertEquals(0L, viewModel.lastSnapshotAt.first())

        viewModel.setBackupIntervalHours(6)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertTrue(viewModel.lastSnapshotAt.first() > 0L)
    }

    @Test
    fun `setBackupIntervalHours does not write a snapshot when no backup code is set`() = runTest {
        viewModel.setBackupIntervalHours(6)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(0L, viewModel.lastSnapshotAt.first())
    }

    @Test
    fun `setBackupEnabled true clamps a legacy zero interval to the default before writing`() = runTest {
        backupCodeStore.setCode("12345678")
        backupSettingsStore.setIntervalHours(0)

        viewModel.setBackupEnabled(true)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(DEFAULT_BACKUP_INTERVAL_HOURS, viewModel.backupIntervalHours.first())
        assertTrue(viewModel.backupEnabled.first())
    }

    @Test
    fun `isBackupCodeSet reflects BackupCodeStore`() = runTest {
        assertFalse(viewModel.isBackupCodeSet())

        viewModel.setBackupCode("12345678")

        assertTrue(viewModel.isBackupCodeSet())
    }

    @Test
    fun `exportSnapshotTo writes an encrypted snapshot of the current state to the given uri`() = runTest {
        backupCodeStore.setCode("12345678")
        database.appRuleDao().upsert(
            AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L),
        )
        val file = java.io.File.createTempFile("export-test", ".json")
        file.deleteOnExit()

        viewModel.exportSnapshotTo(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()

        val bytes = file.readBytes()
        assertTrue(BackupCrypto.isEnvelope(bytes))
        val snapshot = BackupSnapshotSerializer.fromJson(String(BackupCrypto.decrypt(bytes, "12345678"), Charsets.UTF_8))
        assertEquals(listOf("com.example.app"), snapshot.whitelistRules.map { it.packageName })
        assertEquals(AsyncOpState.SUCCESS, viewModel.exportState.first())
    }

    @Test
    fun `exportSnapshotTo sets exportState to ERROR when no backup code is set`() = runTest {
        val file = java.io.File.createTempFile("export-no-code-test", ".json")
        file.deleteOnExit()

        viewModel.exportSnapshotTo(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(AsyncOpState.ERROR, viewModel.exportState.first())
        assertEquals(0L, viewModel.lastSnapshotAt.first())
    }

    @Test
    fun `exportSnapshotTo sets exportState to ERROR when the uri cannot be written`() = runTest {
        backupCodeStore.setCode("12345678")
        val invalidUri = android.net.Uri.fromFile(java.io.File("/nonexistent-dir/does-not-exist.json"))

        viewModel.exportSnapshotTo(invalidUri)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(AsyncOpState.ERROR, viewModel.exportState.first())
        assertEquals(0L, viewModel.lastSnapshotAt.first())
    }

    @Test
    fun `exportSnapshotTo updates lastSnapshotAt on success`() = runTest {
        backupCodeStore.setCode("12345678")
        val file = java.io.File.createTempFile("export-timestamp-test", ".json")
        file.deleteOnExit()
        assertEquals(0L, viewModel.lastSnapshotAt.first())

        viewModel.exportSnapshotTo(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()

        assertTrue(viewModel.lastSnapshotAt.first() > 0L)
    }

    @Test
    fun `resetExportState resets exportState back to IDLE`() = runTest {
        backupCodeStore.setCode("12345678")
        val file = java.io.File.createTempFile("export-reset-test", ".json")
        file.deleteOnExit()
        viewModel.exportSnapshotTo(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()
        assertEquals(AsyncOpState.SUCCESS, viewModel.exportState.first())

        viewModel.resetExportState()

        assertEquals(AsyncOpState.IDLE, viewModel.exportState.first())
    }

    @Test
    fun `beginImport of an encrypted file moves importStep to NeedsCode, and the right code applies the snapshot`() = runTest {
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
                appLanguage = "ru",
                processingEnabled = true,
                autostartEnabled = false,
                backupIntervalHours = DEFAULT_BACKUP_INTERVAL_HOURS,
            ),
            favorites = emptyList(),
        )
        val code = "87654321"
        val salt = BackupCrypto.generateSalt()
        val plaintext = BackupSnapshotSerializer.toJson(snapshot).toByteArray(Charsets.UTF_8)
        val file = java.io.File.createTempFile("import-test", ".json")
        file.deleteOnExit()
        file.writeBytes(BackupCrypto.encrypt(plaintext, BackupCrypto.deriveKey(code, salt), salt))

        viewModel.beginImport(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()

        val step = viewModel.importStep.first()
        assertTrue(step is BackupImportStep.NeedsCode)
        val bytes = (step as BackupImportStep.NeedsCode).bytes

        assertFalse(viewModel.verifyAndImport(bytes, "wrong-code"))
        assertTrue(viewModel.importStep.first() is BackupImportStep.NeedsCode)

        assertTrue(viewModel.verifyAndImport(bytes, code))
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(BackupImportStep.None, viewModel.importStep.first())
        val rules = database.appRuleDao().observeAll(RuleKind.WHITELIST).first()
        assertEquals(listOf("com.example.imported"), rules.map { it.packageName })
        assertEquals(AsyncOpState.SUCCESS, viewModel.importState.first())
        assertEquals("ru", processingStateStore.appLanguage.value)
        assertEquals(true, processingStateStore.enabled.value)
        assertEquals(false, processingStateStore.autostartEnabled.value)
    }

    @Test
    fun `beginImport of a legacy plaintext file returns ERROR and does not apply the snapshot`() = runTest {
        val snapshot = BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            createdAt = 1L,
            whitelistRules = listOf(
                WhitelistRuleSnapshot(
                    packageName = "com.example.legacy",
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
                appLanguage = null,
                processingEnabled = true,
                autostartEnabled = false,
                backupIntervalHours = DEFAULT_BACKUP_INTERVAL_HOURS,
            ),
            favorites = emptyList(),
        )
        val file = java.io.File.createTempFile("import-legacy-test", ".json")
        file.deleteOnExit()
        file.writeText(BackupSnapshotSerializer.toJson(snapshot))

        viewModel.beginImport(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(BackupImportStep.None, viewModel.importStep.first())
        assertFalse(backupRepository.hasAnyUserData())
        assertEquals(AsyncOpState.ERROR, viewModel.importState.first())
    }

    @Test
    fun `setBackupEnabled false deletes the local snapshot file after enabling wrote one`() = runTest {
        backupCodeStore.setCode("12345678")
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val snapshotFile = com.hushbox.app.backup.backupSnapshotFile(context)

        viewModel.setBackupEnabled(true)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertTrue(snapshotFile.exists())

        viewModel.setBackupEnabled(false)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertFalse(snapshotFile.exists())
    }

    @Test
    fun `beginImport sets importState to ERROR when the file contains invalid JSON`() = runTest {
        val file = java.io.File.createTempFile("import-invalid-test", ".json")
        file.deleteOnExit()
        file.writeText("not valid json")

        viewModel.beginImport(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(AsyncOpState.ERROR, viewModel.importState.first())
    }

    @Test
    fun `resetImportState resets importState back to IDLE`() = runTest {
        val file = java.io.File.createTempFile("import-reset-test", ".json")
        file.deleteOnExit()
        file.writeText("not valid json")
        viewModel.beginImport(android.net.Uri.fromFile(file))
        mainDispatcher.scheduler.advanceUntilIdle()
        assertEquals(AsyncOpState.ERROR, viewModel.importState.first())

        viewModel.resetImportState()

        assertEquals(AsyncOpState.IDLE, viewModel.importState.first())
    }
}
