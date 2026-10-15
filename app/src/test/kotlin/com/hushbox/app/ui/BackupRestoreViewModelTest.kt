package com.hushbox.app.ui

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.resetHushboxRetentionStorage
import com.hushbox.app.data.local.resetHushboxBackupStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.retentionStore
import com.hushbox.app.data.local.backupSettingsStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.backup.BackupCodeStore
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.BackupSnapshot
import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.backup.BackupSnapshotSerializer
import com.hushbox.app.backup.DEFAULT_BACKUP_INTERVAL_HOURS
import com.hushbox.app.backup.FakeBackupCodeStore
import com.hushbox.app.backup.SettingsSnapshot
import com.hushbox.app.backup.WhitelistRuleSnapshot
import com.hushbox.app.backup.backupSnapshotFile
import com.hushbox.app.backup.crypto.BackupCrypto
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.repository.AppBlacklistRuleRepositoryImpl
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.BackupRepository
import com.hushbox.app.data.repository.BackupRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val TEST_CODE = "12345678"

/**
 * [BackupRestoreViewModel] — тонкая обёртка над [BackupSnapshotRunner], но именно она связывает
 * гейт-экран в [MainActivity] с раннером: тест проверяет, что делегирование реально работает, а не
 * только компилируется.
 */
@RunWith(RobolectricTestRunner::class)
class BackupRestoreViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: BackupRepository
    private lateinit var backupSettingsStore: BackupSettingsStore
    private lateinit var backupCodeStore: BackupCodeStore
    private lateinit var context: android.content.Context
    private lateinit var scope: CoroutineScope
    private lateinit var runner: BackupSnapshotRunner
    private lateinit var viewModel: BackupRestoreViewModel

    private val testDispatcher = StandardTestDispatcher()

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
        context.resetHushboxSettingsStorage()
        context.resetHushboxRetentionStorage()
        context.resetHushboxBackupStorage()
        context.getSharedPreferences("hushbox_backup_code_store", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        backupSettingsStore = context.backupSettingsStore()
        backupCodeStore = FakeBackupCodeStore(context)
        repository = BackupRepositoryImpl(
            database.appRuleDao(),
            database.notificationDao(),
            database,
            context.retentionStore(),
            context.processingStateStore(),
            backupSettingsStore,
            com.hushbox.app.widget.WidgetAppearanceStore(context, com.hushbox.app.data.local.testApplicationScope(), com.hushbox.app.widget.NoOpWidgetUpdater),
            AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao()),
            AppBlacklistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao()),
            ClassifierDataRepositoryImpl(database.notificationFeatureDao(), database.notificationEventDao(), database.appAffinityDao(), database.classifierWeightsDao(), database.classifierWeightsPairDao(), database.contentAffinityDao(), database.senderAffinityDao()),
            context,
        )
        scope = CoroutineScope(SupervisorJob() + testDispatcher)
        runner = BackupSnapshotRunner(repository, backupSettingsStore, backupCodeStore, context, scope)
        viewModel = BackupRestoreViewModel(runner)
        backupSnapshotFile(context).delete()
    }

    @After
    fun tearDown() {
        scope.cancel()
        database.close()
        backupSnapshotFile(context).delete()
    }

    private fun writeEncryptedSnapshotFileWithoutCachingKey() {
        val salt = BackupCrypto.generateSalt()
        val key = BackupCrypto.deriveKey(TEST_CODE, salt)
        val snapshot = BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            createdAt = 777L,
            whitelistRules = listOf(
                WhitelistRuleSnapshot(
                    packageName = "com.example.restored",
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
        val plaintext = BackupSnapshotSerializer.toJson(snapshot).toByteArray(Charsets.UTF_8)
        val file = backupSnapshotFile(context)
        file.parentFile?.mkdirs()
        file.writeBytes(BackupCrypto.encrypt(plaintext, key, salt))
    }

    @Test
    fun `needsRestoreCode starts null when there is nothing to restore`() = runTest(testDispatcher) {
        assertNull(viewModel.needsRestoreCode.first())
    }

    @Test
    fun `needsRestoreCode reflects the runner once an encrypted snapshot is found without a cached key`() = runTest(testDispatcher) {
        writeEncryptedSnapshotFileWithoutCachingKey()

        runner.restoreIfNeeded()

        assertEquals(runner.needsRestoreCode.value, viewModel.needsRestoreCode.value)
        assertTrue(viewModel.needsRestoreCode.value != null)
    }

    @Test
    fun `verifyCode with the right code applies the snapshot and clears needsRestoreCode`() = runTest {
        writeEncryptedSnapshotFileWithoutCachingKey()
        runner.restoreIfNeeded()

        val verified = viewModel.verifyCode(TEST_CODE)
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(verified)
        assertNull(viewModel.needsRestoreCode.value)
        assertTrue(repository.hasAnyUserData())
    }

    @Test
    fun `verifyCode with the wrong code returns false and keeps needsRestoreCode`() = runTest {
        writeEncryptedSnapshotFileWithoutCachingKey()
        runner.restoreIfNeeded()

        val verified = viewModel.verifyCode("wrong-code")

        assertFalse(verified)
        assertTrue(viewModel.needsRestoreCode.value != null)
        assertFalse(repository.hasAnyUserData())
    }

    @Test
    fun `skip clears needsRestoreCode without applying the snapshot`() = runTest(testDispatcher) {
        writeEncryptedSnapshotFileWithoutCachingKey()
        runner.restoreIfNeeded()

        viewModel.skip()

        assertNull(viewModel.needsRestoreCode.value)
        assertFalse(repository.hasAnyUserData())
    }
}
