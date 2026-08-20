package com.hushbox.app.data.repository

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.DEFAULT_BACKUP_INTERVAL_HOURS
import com.hushbox.app.boot.BootCompletedReceiver
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var retentionStore: RetentionStore
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var backupSettingsStore: BackupSettingsStore
    private lateinit var repository: BackupRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_retention", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_backup", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        retentionStore = RetentionStore(context)
        processingStateStore = ProcessingStateStore(context)
        backupSettingsStore = BackupSettingsStore(context)
        repository = BackupRepositoryImpl(
            database.appRuleDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            retentionStore,
            processingStateStore,
            backupSettingsStore,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `hasAnyUserData is false on an empty database`() = runTest {
        assertFalse(repository.hasAnyUserData())
    }

    @Test
    fun `hasAnyUserData is true when a whitelist rule exists`() = runTest {
        database.appRuleDao().upsert(sampleWhitelistRule())

        assertTrue(repository.hasAnyUserData())
    }

    @Test
    fun `buildSnapshot then applySnapshot on a fresh database round trips rules, weights and settings`() = runTest {
        database.appRuleDao().upsert(sampleWhitelistRule())
        database.appRuleDao().upsert(sampleBlacklistRule())
        database.classifierWeightsDao().upsert(ClassifierWeightsEntity.DEFAULT.copy(wAffinity = 0.42, updatedAt = 123L))
        database.classifierWeightsPairDao().upsert(sampleWeightsPair())
        retentionStore.setRetentionDays(7)
        processingStateStore.setProcessRuleNotifications(false)
        processingStateStore.setShowReadNotifications(true)
        processingStateStore.setAppLanguage("en")
        processingStateStore.setEnabled(false)
        processingStateStore.setAutostartEnabled(true)
        backupSettingsStore.setIntervalHours(72)

        val snapshot = repository.buildSnapshot(now = 999L)

        // "Восстановление" на другую пустую БД тех же стораджей — типичный сценарий переустановки.
        database.appRuleDao().deleteAll(RuleKind.WHITELIST)
        database.appRuleDao().deleteAll(RuleKind.BLACKLIST)
        database.classifierWeightsPairDao().deleteAll()
        retentionStore.setRetentionDays(30)
        processingStateStore.setProcessRuleNotifications(true)
        processingStateStore.setShowReadNotifications(false)
        processingStateStore.setAppLanguage("ru")
        processingStateStore.setEnabled(true)
        processingStateStore.setAutostartEnabled(false)
        backupSettingsStore.setIntervalHours(12)

        repository.applySnapshot(snapshot)

        // id — суррогатный autoIncrement, снапшот его не переносит (см. AppRuleDao.replaceAll), сравниваем без него.
        assertEquals(sampleWhitelistRule(), database.appRuleDao().observeAll(RuleKind.WHITELIST).first().single().copy(id = 0))
        assertEquals(sampleBlacklistRule(), database.appRuleDao().observeAll(RuleKind.BLACKLIST).first().single().copy(id = 0))
        assertEquals(0.42, database.classifierWeightsDao().get()?.wAffinity)
        assertEquals(listOf(sampleWeightsPair()), database.classifierWeightsPairDao().observeAll().first())
        assertEquals(7, retentionStore.retentionDays.value)
        assertEquals(false, processingStateStore.processRuleNotifications.value)
        assertEquals(true, processingStateStore.showReadNotifications.value)
        assertEquals("en", processingStateStore.appLanguage.value)
        assertEquals(false, processingStateStore.enabled.value)
        assertEquals(true, processingStateStore.autostartEnabled.value)
        assertEquals(72, backupSettingsStore.intervalHours.value)
    }

    @Test
    fun `buildSnapshot omits appLanguage when the user never chose one explicitly`() = runTest {
        val snapshot = repository.buildSnapshot(now = 999L)

        assertEquals(null, snapshot.settings.appLanguage)
    }

    @Test
    fun `applySnapshot with a null appLanguage leaves the currently selected language untouched`() = runTest {
        processingStateStore.setAppLanguage("en")
        val snapshot = repository.buildSnapshot(now = 999L)
        val snapshotWithNoLanguage = snapshot.copy(settings = snapshot.settings.copy(appLanguage = null))
        processingStateStore.setAppLanguage("ru")

        repository.applySnapshot(snapshotWithNoLanguage)

        assertEquals("ru", processingStateStore.appLanguage.value)
    }

    @Test
    fun `applySnapshot syncs the BootCompletedReceiver component state to match autostartEnabled`() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val receiver = ComponentName(context, BootCompletedReceiver::class.java)
        val snapshot = repository.buildSnapshot(now = 999L)
        val enabledSnapshot = snapshot.copy(settings = snapshot.settings.copy(autostartEnabled = true))
        val disabledSnapshot = snapshot.copy(settings = snapshot.settings.copy(autostartEnabled = false))

        repository.applySnapshot(enabledSnapshot)
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            context.packageManager.getComponentEnabledSetting(receiver),
        )

        repository.applySnapshot(disabledSnapshot)
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            context.packageManager.getComponentEnabledSetting(receiver),
        )
    }

    @Test
    fun `applySnapshot is idempotent — applying the same snapshot twice does not duplicate rules`() = runTest {
        database.appRuleDao().upsert(sampleWhitelistRule())
        val snapshot = repository.buildSnapshot(now = 999L)

        repository.applySnapshot(snapshot)
        repository.applySnapshot(snapshot)

        assertEquals(1, database.appRuleDao().observeAll(RuleKind.WHITELIST).first().size)
    }

    private fun sampleWhitelistRule() = AppRuleEntity(
        kind = RuleKind.WHITELIST,
        packageName = "com.example.app",
        channelId = "messages",
        enabled = true,
        createdAt = 1000L,
        textPattern = null,
    )

    private fun sampleBlacklistRule() = AppRuleEntity(
        kind = RuleKind.BLACKLIST,
        packageName = "com.example.spam",
        channelId = "",
        enabled = true,
        createdAt = 2000L,
        textPattern = "promo",
    )

    private fun sampleWeightsPair() = ClassifierWeightsPairEntity(
        packageName = "com.example.app",
        channelId = "messages",
        wBias = -0.5,
        wChannelImportance = 1.8,
        wCategoryPrior = 0.9,
        wAffinity = 0.1,
        updateCount = 3,
        updatedAt = 3000L,
    )
}
