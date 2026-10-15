package com.hushbox.app.backup

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.resetHushboxRetentionStorage
import com.hushbox.app.data.local.resetHushboxBackupStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.retentionStore
import com.hushbox.app.data.local.backupSettingsStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.backup.crypto.BackupCrypto
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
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
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val HOUR_MS = 60 * 60 * 1000L
private const val TEST_CODE = "12345678"

@RunWith(RobolectricTestRunner::class)
class BackupSnapshotRunnerTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: BackupRepository
    private lateinit var backupSettingsStore: BackupSettingsStore
    private lateinit var backupCodeStore: BackupCodeStore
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
        context.resetHushboxSettingsStorage()
        context.resetHushboxRetentionStorage()
        context.resetHushboxBackupStorage()
        context.getSharedPreferences("hushbox_backup_code_store", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        backupSettingsStore = context.backupSettingsStore()
        backupCodeStore = FakeBackupCodeStore(context)
        processingStateStore = context.processingStateStore()
        repository = BackupRepositoryImpl(
            database.appRuleDao(),
            database.notificationDao(),
            database,
            context.retentionStore(),
            processingStateStore,
            backupSettingsStore,
            com.hushbox.app.widget.WidgetAppearanceStore(context, com.hushbox.app.data.local.testApplicationScope(), com.hushbox.app.widget.NoOpWidgetUpdater),
            AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao()),
            AppBlacklistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao()),
            ClassifierDataRepositoryImpl(database.notificationFeatureDao(), database.notificationEventDao(), database.appAffinityDao(), database.classifierWeightsDao(), database.classifierWeightsPairDao(), database.contentAffinityDao(), database.senderAffinityDao()),
            context,
        )
        runner = BackupSnapshotRunner(repository, backupSettingsStore, backupCodeStore, context, CoroutineScope(SupervisorJob()))
        backupSnapshotFile(context).delete()
    }

    @After
    fun tearDown() {
        database.close()
        backupSnapshotFile(context).delete()
    }

    @Test
    fun `writeSnapshotIfDue writes a file and records lastSnapshotAt when never run before`() = runTest {
        backupSettingsStore.setBackupEnabled(true)
        backupCodeStore.setCode(TEST_CODE)
        val now = 100 * HOUR_MS

        runner.writeSnapshotIfDue(now)

        assertTrue(backupSnapshotFile(context).exists())
        assertEquals(now, backupSettingsStore.lastSnapshotAt.value)
    }

    @Test
    fun `writeSnapshotIfDue is a no-op when the interval has not elapsed yet`() = runTest {
        backupSettingsStore.setBackupEnabled(true)
        backupCodeStore.setCode(TEST_CODE)
        val now = 100 * HOUR_MS
        backupSettingsStore.setIntervalHours(24)
        backupSettingsStore.setLastSnapshotAt(now - 1 * HOUR_MS)

        runner.writeSnapshotIfDue(now)

        assertFalse(backupSnapshotFile(context).exists())
    }

    @Test
    fun `writeSnapshotIfDue is a no-op when backup is disabled`() = runTest {
        backupCodeStore.setCode(TEST_CODE)
        val now = 100 * HOUR_MS

        runner.writeSnapshotIfDue(now)

        assertFalse(backupSnapshotFile(context).exists())
    }

    @Test
    fun `writeSnapshotNow is a no-op when no backup code was ever set`() = runTest {
        backupSettingsStore.setBackupEnabled(true)

        runner.writeSnapshotNow(now = 500L)

        assertFalse(backupSnapshotFile(context).exists())
    }

    @Test
    fun `writeSnapshotNow writes an encrypted snapshot of the current whitelist rules to disk`() = runTest {
        backupCodeStore.setCode(TEST_CODE)
        database.appRuleDao().upsert(
            AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L),
        )

        runner.writeSnapshotNow(now = 500L)

        val bytes = backupSnapshotFile(context).readBytes()
        assertTrue(BackupCrypto.isEnvelope(bytes))
        val snapshot = BackupSnapshotSerializer.fromJson(String(BackupCrypto.decrypt(bytes, TEST_CODE), Charsets.UTF_8))
        assertEquals(1, snapshot.whitelistRules.size)
        assertEquals("com.example.app", snapshot.whitelistRules.first().packageName)
    }

    @Test
    fun `writeSnapshotNow does not leave a leftover tmp file behind`() = runTest {
        backupCodeStore.setCode(TEST_CODE)

        runner.writeSnapshotNow(now = 500L)

        val tmpFile = java.io.File(backupSnapshotFile(context).parentFile, "${backupSnapshotFile(context).name}.tmp")
        assertFalse(tmpFile.exists())
    }

    @Test
    fun `writeSnapshotNow then restoreIfNeeded round trips a favorite notification with its attachment through encryption`() = runTest {
        backupCodeStore.setCode(TEST_CODE)
        val attachmentPath = com.hushbox.app.notification.NotificationAttachmentStore.write(context, "fav-key", byteArrayOf(9, 8, 7))
        database.notificationDao().insert(
            com.hushbox.app.data.local.NotificationEntity(
                notificationKey = "fav-key",
                packageName = "com.example.chat",
                title = "Alice",
                text = "Привет",
                postedAt = 5000L,
                isFavorite = true,
                attachmentPath = attachmentPath,
            ),
        )

        runner.writeSnapshotNow(now = 500L)
        database.notificationDao().deleteAll()
        java.io.File(attachmentPath).delete()

        runner.restoreIfNeeded()

        val restored = database.notificationDao().getAllFavorites().single()
        assertEquals("fav-key", restored.notificationKey)
        assertEquals("Привет", restored.text)
        assertArrayEquals(byteArrayOf(9, 8, 7), java.io.File(requireNotNull(restored.attachmentPath)).readBytes())
    }

    @Test
    fun `start re-checks the interval on every loop tick while the process stays alive`() = runTest {
        backupSettingsStore.setBackupEnabled(true)
        backupCodeStore.setCode(TEST_CODE)
        backupSettingsStore.setIntervalHours(1)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val loopRunner = BackupSnapshotRunner(repository, backupSettingsStore, backupCodeStore, context, scope)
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
        writeEncryptedSnapshotFileDirectly(otherPackage = "com.example.other")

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
    fun `restoreIfNeeded sets needsRestoreCode for an encrypted snapshot when there is no cached local key`() = runTest {
        // Типичный случай — переустановка: Keystore-кэш BackupCodeStore install-bound и не
        // переживает её, поэтому дальше расшифровать снапшот кэшем нечем (см. BackupSnapshotRunner).
        // Файл шифруется ключом в обход backupCodeStore.setCode, чтобы его кэш остался пустым —
        // именно так это и выглядит после переустановки.
        val salt = BackupCrypto.generateSalt()
        val key = BackupCrypto.deriveKey(TEST_CODE, salt)
        val plaintext = BackupSnapshotSerializer.toJson(testSnapshot("com.example.restored")).toByteArray(Charsets.UTF_8)
        val envelope = BackupCrypto.encrypt(plaintext, key, salt)
        val file = backupSnapshotFile(context)
        file.parentFile?.mkdirs()
        file.writeBytes(envelope)

        runner.restoreIfNeeded()

        assertFalse(repository.hasAnyUserData())
        assertArrayEquals(envelope, runner.needsRestoreCode.value)
    }

    @Test
    fun `verifyRestoreCode with the right code applies the snapshot and clears needsRestoreCode`() = runTest {
        // Собственный runner на тестовом диспетчере — verifyRestoreCode применяет снапшот
        // асинхронно в applicationScope (см. BackupSnapshotRunner), нужен виртуальный
        // testScheduler, чтобы дождаться этого запуском advanceUntilIdle().
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val testRunner = BackupSnapshotRunner(repository, backupSettingsStore, backupCodeStore, context, scope)
        val salt = BackupCrypto.generateSalt()
        val key = BackupCrypto.deriveKey(TEST_CODE, salt)
        val plaintext = BackupSnapshotSerializer.toJson(testSnapshot("com.example.restored")).toByteArray(Charsets.UTF_8)
        val file = backupSnapshotFile(context)
        file.parentFile?.mkdirs()
        file.writeBytes(BackupCrypto.encrypt(plaintext, key, salt))
        testRunner.restoreIfNeeded()

        val verified = testRunner.verifyRestoreCode(TEST_CODE)
        testScheduler.advanceUntilIdle()

        assertTrue(verified)
        assertEquals(null, testRunner.needsRestoreCode.value)
        val rules = database.appRuleDao().observeAll(RuleKind.WHITELIST).first()
        assertEquals(listOf("com.example.restored"), rules.map { it.packageName })
        assertEquals(777L, backupSettingsStore.lastRestoredSnapshotAt.value)

        scope.cancel()
    }

    @Test
    fun `verifyRestoreCode with the wrong code returns false and keeps needsRestoreCode`() = runTest {
        val salt = BackupCrypto.generateSalt()
        val key = BackupCrypto.deriveKey(TEST_CODE, salt)
        val plaintext = BackupSnapshotSerializer.toJson(testSnapshot("com.example.restored")).toByteArray(Charsets.UTF_8)
        val file = backupSnapshotFile(context)
        file.parentFile?.mkdirs()
        file.writeBytes(BackupCrypto.encrypt(plaintext, key, salt))
        runner.restoreIfNeeded()

        val verified = runner.verifyRestoreCode("wrong-code")

        assertFalse(verified)
        assertTrue(runner.needsRestoreCode.value != null)
        assertFalse(repository.hasAnyUserData())
    }

    @Test
    fun `skipRestoreCode clears needsRestoreCode without applying the snapshot`() = runTest {
        val salt = BackupCrypto.generateSalt()
        val key = BackupCrypto.deriveKey(TEST_CODE, salt)
        val plaintext = BackupSnapshotSerializer.toJson(testSnapshot("com.example.restored")).toByteArray(Charsets.UTF_8)
        val file = backupSnapshotFile(context)
        file.parentFile?.mkdirs()
        file.writeBytes(BackupCrypto.encrypt(plaintext, key, salt))
        runner.restoreIfNeeded()

        runner.skipRestoreCode()

        assertEquals(null, runner.needsRestoreCode.value)
        assertFalse(repository.hasAnyUserData())
    }

    @Test
    fun `restoreIfNeeded imports an encrypted snapshot found on disk when the local key cache is still present`() = runTest {
        // Значения, обратные тем, что запишет writeEncryptedSnapshotFileDirectly ниже — так assert
        // после restoreIfNeeded подтверждает, что настройки реально перенеслись, а не совпали случайно.
        processingStateStore.setEnabled(false)
        processingStateStore.setAutostartEnabled(true)
        backupSettingsStore.setIntervalHours(3)
        writeEncryptedSnapshotFileDirectly(otherPackage = "com.example.restored")

        runner.restoreIfNeeded()

        val rules = database.appRuleDao().observeAll(RuleKind.WHITELIST).first()
        assertEquals(listOf("com.example.restored"), rules.map { it.packageName })
        assertEquals(777L, backupSettingsStore.lastRestoredSnapshotAt.value)
        assertEquals("ru", processingStateStore.appLanguage.value)
        assertEquals(true, processingStateStore.enabled.value)
        assertEquals(false, processingStateStore.autostartEnabled.value)
        assertEquals(DEFAULT_BACKUP_INTERVAL_HOURS, backupSettingsStore.intervalHours.value)
    }

    @Test
    fun `restoreIfNeeded ignores a legacy plaintext snapshot found on disk`() = runTest {
        val snapshot = testSnapshot(otherPackage = "com.example.legacy")
        val file = backupSnapshotFile(context)
        file.parentFile?.mkdirs()
        file.writeText(BackupSnapshotSerializer.toJson(snapshot))

        runner.restoreIfNeeded()

        assertFalse(repository.hasAnyUserData())
    }

    private fun testSnapshot(otherPackage: String) = BackupSnapshot(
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
            appLanguage = "ru",
            processingEnabled = true,
            autostartEnabled = false,
            backupIntervalHours = DEFAULT_BACKUP_INTERVAL_HOURS,
        ),
        favorites = emptyList(),
    )

    private suspend fun writeEncryptedSnapshotFileDirectly(otherPackage: String) {
        backupCodeStore.setCode(TEST_CODE)
        val key = backupCodeStore.cachedKeyOrNull()!!
        val salt = backupCodeStore.saltOrNull()!!
        val plaintext = BackupSnapshotSerializer.toJson(testSnapshot(otherPackage)).toByteArray(Charsets.UTF_8)
        val file = backupSnapshotFile(context)
        file.parentFile?.mkdirs()
        file.writeBytes(BackupCrypto.encrypt(plaintext, key, salt))
    }
}
