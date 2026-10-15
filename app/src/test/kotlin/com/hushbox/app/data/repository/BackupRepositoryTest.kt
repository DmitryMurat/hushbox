package com.hushbox.app.data.repository

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.resetHushboxRetentionStorage
import com.hushbox.app.data.local.resetHushboxBackupStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.retentionStore
import com.hushbox.app.data.local.backupSettingsStore
import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.DEFAULT_BACKUP_INTERVAL_HOURS
import com.hushbox.app.boot.BootCompletedReceiver
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.SenderAffinityEntity
import com.hushbox.app.backup.AppAffinitySnapshot
import com.hushbox.app.backup.WeightsPairSnapshot
import com.hushbox.app.data.local.testApplicationScope
import com.hushbox.app.notification.NotificationAttachmentStore
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.widget.NoOpWidgetUpdater
import com.hushbox.app.widget.WidgetAppearance
import com.hushbox.app.widget.WidgetAppearanceStore
import com.hushbox.app.widget.WidgetFont
import kotlinx.coroutines.flow.first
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
class BackupRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var retentionStore: RetentionStore
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var backupSettingsStore: BackupSettingsStore
    private lateinit var widgetAppearanceStore: WidgetAppearanceStore
    private lateinit var context: android.content.Context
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
        context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.resetHushboxSettingsStorage()
        context.resetHushboxRetentionStorage()
        context.resetHushboxBackupStorage()
        NotificationAttachmentStore.dir(context).listFiles()?.forEach { it.delete() }
        retentionStore = context.retentionStore()
        processingStateStore = context.processingStateStore()
        backupSettingsStore = context.backupSettingsStore()
        widgetAppearanceStore = WidgetAppearanceStore(context, testApplicationScope(), NoOpWidgetUpdater)
        repository = BackupRepositoryImpl(
            database.appRuleDao(),
            database.notificationDao(),
            database,
            retentionStore,
            processingStateStore,
            backupSettingsStore,
            widgetAppearanceStore,
            AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao()),
            AppBlacklistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao()),
            ClassifierDataRepositoryImpl(database.notificationFeatureDao(), database.notificationEventDao(), database.appAffinityDao(), database.classifierWeightsDao(), database.classifierWeightsPairDao(), database.contentAffinityDao(), database.senderAffinityDao()),
            context,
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
    fun `hasAnyUserData is true when only channel or sender affinity exists`() = runTest {
        database.appAffinityDao().upsert(sampleAppAffinity())
        assertTrue(repository.hasAnyUserData())

        database.appAffinityDao().deleteAll()
        assertFalse(repository.hasAnyUserData())

        database.senderAffinityDao().upsert(sampleSenderAffinity())
        assertTrue(repository.hasAnyUserData())
    }

    @Test
    fun `buildSnapshot then applySnapshot on a fresh database round trips rules, weights and settings`() = runTest {
        database.appRuleDao().upsert(sampleWhitelistRule())
        database.appRuleDao().upsert(sampleBlacklistRule())
        database.classifierWeightsDao().upsert(ClassifierWeightsEntity.DEFAULT.copy(wAffinity = 0.42, updatedAt = 123L))
        database.classifierWeightsPairDao().upsert(sampleWeightsPair())
        database.appAffinityDao().upsert(sampleAppAffinity())
        database.senderAffinityDao().upsert(sampleSenderAffinity())
        retentionStore.setRetentionDays(7)
        processingStateStore.setProcessRuleNotifications(false)
        processingStateStore.setAppLanguage("en")
        processingStateStore.setEnabled(false)
        processingStateStore.setAutostartEnabled(true)
        backupSettingsStore.setIntervalHours(72)
        widgetAppearanceStore.replace(
            WidgetAppearance(
                fontFamily = WidgetFont.SERIF.family,
                fontColorArgb = Color.Black.toArgb(),
                iconColorArgb = Color.Yellow.toArgb(),
                backgroundColorArgb = Color.White.toArgb(),
                transparencyPercent = 30,
            ),
        )

        val snapshot = repository.buildSnapshot(now = 999L)

        // "Восстановление" на другую пустую БД тех же стораджей — типичный сценарий переустановки.
        database.appRuleDao().deleteAll(RuleKind.WHITELIST)
        database.appRuleDao().deleteAll(RuleKind.BLACKLIST)
        database.classifierWeightsPairDao().deleteAll()
        database.appAffinityDao().deleteAll()
        database.senderAffinityDao().deleteAll()
        retentionStore.setRetentionDays(30)
        processingStateStore.setProcessRuleNotifications(true)
        processingStateStore.setAppLanguage("ru")
        processingStateStore.setEnabled(true)
        processingStateStore.setAutostartEnabled(false)
        backupSettingsStore.setIntervalHours(12)
        widgetAppearanceStore.replace(WidgetAppearance())

        repository.applySnapshot(snapshot)

        // id — суррогатный autoIncrement, снапшот его не переносит (см. AppRuleDao.replaceAll), сравниваем без него.
        assertEquals(sampleWhitelistRule(), database.appRuleDao().observeAll(RuleKind.WHITELIST).first().single().copy(id = 0))
        assertEquals(sampleBlacklistRule(), database.appRuleDao().observeAll(RuleKind.BLACKLIST).first().single().copy(id = 0))
        assertEquals(0.42, database.classifierWeightsDao().get()?.wAffinity)
        assertEquals(listOf(sampleWeightsPair()), database.classifierWeightsPairDao().observeAll().first())
        assertEquals(listOf(sampleAppAffinity()), database.appAffinityDao().observeAll().first())
        assertEquals(listOf(sampleSenderAffinity()), database.senderAffinityDao().observeAll().first())
        assertEquals(7, retentionStore.retentionDays.value)
        assertEquals(false, processingStateStore.processRuleNotifications.value)
        assertEquals("en", processingStateStore.appLanguage.value)
        assertEquals(false, processingStateStore.enabled.value)
        assertEquals(true, processingStateStore.autostartEnabled.value)
        assertEquals(72, backupSettingsStore.intervalHours.value)
        assertEquals(WidgetFont.SERIF.family, widgetAppearanceStore.appearance.value.fontFamily)
        assertEquals(Color.Black.toArgb(), widgetAppearanceStore.appearance.value.fontColorArgb)
        assertEquals(Color.Yellow.toArgb(), widgetAppearanceStore.appearance.value.iconColorArgb)
        assertEquals(Color.White.toArgb(), widgetAppearanceStore.appearance.value.backgroundColorArgb)
        assertEquals(30, widgetAppearanceStore.appearance.value.transparencyPercent)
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

    @Test
    fun `buildSnapshot includes favorite notifications but not non-favorite ones`() = runTest {
        database.notificationDao().insert(sampleFavorite())
        database.notificationDao().insert(sampleFavorite().copy(notificationKey = "not-favorite", isFavorite = false))

        val snapshot = repository.buildSnapshot(now = 999L)

        val favorite = snapshot.favorites.single()
        assertEquals("key-1", favorite.notificationKey)
        assertEquals("com.example.chat", favorite.packageName)
        assertEquals("Alice", favorite.title)
        assertEquals("Привет", favorite.text)
        assertEquals(5000L, favorite.postedAt)
        assertEquals("IMPORTANT", favorite.correctedPriority)
    }

    @Test
    fun `buildSnapshot then applySnapshot on a fresh database restores a favorite as favorite`() = runTest {
        database.notificationDao().insert(sampleFavorite())
        val snapshot = repository.buildSnapshot(now = 999L)
        database.notificationDao().deleteAll()

        repository.applySnapshot(snapshot)

        val restored = database.notificationDao().getAllFavorites().single()
        assertEquals("key-1", restored.notificationKey)
        assertEquals("Alice", restored.title)
        assertEquals("Привет", restored.text)
        assertTrue(restored.isFavorite)
        assertEquals(Priority.IMPORTANT, restored.correctedPriority)
    }

    @Test
    fun `applySnapshot with a favorite is idempotent — applying twice does not duplicate the row`() = runTest {
        database.notificationDao().insert(sampleFavorite())
        val snapshot = repository.buildSnapshot(now = 999L)
        database.notificationDao().deleteAll()

        repository.applySnapshot(snapshot)
        repository.applySnapshot(snapshot)

        assertEquals(1, database.notificationDao().getAllFavorites().size)
    }

    @Test
    fun `applySnapshot restores a favorite that already exists by marking it favorite instead of inserting a duplicate`() = runTest {
        val id = database.notificationDao().insert(sampleFavorite().copy(isFavorite = false))
        database.notificationDao().setFavorite(id, true)
        val snapshot = repository.buildSnapshot(now = 999L)
        database.notificationDao().setFavorite(id, false)

        repository.applySnapshot(snapshot)

        assertEquals(1, database.notificationDao().observeAll().first().size)
        assertTrue(database.notificationDao().findById(id)!!.isFavorite)
    }

    @Test
    fun `buildSnapshot then applySnapshot round trips the attachment file bytes`() = runTest {
        val attachmentBytes = byteArrayOf(1, 2, 3, 4, 5)
        val path = NotificationAttachmentStore.write(context, "key-1", attachmentBytes)
        database.notificationDao().insert(sampleFavorite().copy(attachmentPath = path))
        val snapshot = repository.buildSnapshot(now = 999L)
        assertEquals("key-1", snapshot.favorites.single().notificationKey)

        database.notificationDao().deleteAll()
        File(path).delete()

        repository.applySnapshot(snapshot)

        val restoredPath = database.notificationDao().getAllFavorites().single().attachmentPath
        assertEquals(attachmentBytes.toList(), File(requireNotNull(restoredPath)).readBytes().toList())
    }

    @Test
    fun `buildSnapshot omits attachmentBase64 when a favorite has no attachment`() = runTest {
        database.notificationDao().insert(sampleFavorite())

        val snapshot = repository.buildSnapshot(now = 999L)

        assertNull(snapshot.favorites.single().attachmentBase64)
    }

    @Test
    fun `applySnapshot clears pair weights not present in the snapshot`() = runTest {
        database.classifierWeightsPairDao().upsert(sampleWeightsPair())
        database.classifierWeightsPairDao().upsert(
            sampleWeightsPair().copy(packageName = "com.other.app", channelId = "other"),
        )
        val snapshot = repository.buildSnapshot(now = 999L).copy(
            classifierWeightsPairs = listOf(
                WeightsPairSnapshot(
                    packageName = "com.example.app",
                    channelId = "messages",
                    wBias = -0.5,
                    wChannelImportance = 1.8,
                    wCategoryPrior = 0.9,
                    wAffinity = 0.1,
                    updateCount = 3,
                    updatedAt = 3000L,
                ),
            ),
        )

        repository.applySnapshot(snapshot)

        assertEquals(listOf(sampleWeightsPair()), database.classifierWeightsPairDao().observeAll().first())
    }

    @Test
    fun `applySnapshot replaces channel and sender affinity with the snapshot`() = runTest {
        database.appAffinityDao().upsert(sampleAppAffinity())
        database.appAffinityDao().upsert(sampleAppAffinity().copy(packageName = "com.other.app", channelId = "promo"))
        database.senderAffinityDao().upsert(sampleSenderAffinity())
        database.senderAffinityDao().upsert(sampleSenderAffinity().copy(senderId = "shop"))
        val snapshot = repository.buildSnapshot(now = 999L).copy(
            appAffinities = listOf(
                AppAffinitySnapshot(
                    packageName = "com.example.app",
                    channelId = "messages",
                    opens = 3.0,
                    dismissals = 0.0,
                    score = 1.0,
                    updatedAt = 4000L,
                ),
            ),
            senderAffinities = emptyList(),
        )

        repository.applySnapshot(snapshot)

        assertEquals(
            listOf(sampleAppAffinity().copy(opens = 3.0, dismissals = 0.0, score = 1.0, updatedAt = 4000L)),
            database.appAffinityDao().observeAll().first(),
        )
        assertTrue(database.senderAffinityDao().observeAll().first().isEmpty())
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

    private fun sampleFavorite() = NotificationEntity(
        notificationKey = "key-1",
        packageName = "com.example.chat",
        title = "Alice",
        text = "Привет",
        postedAt = 5000L,
        correctedPriority = Priority.IMPORTANT,
        isFavorite = true,
    )

    private fun sampleAppAffinity() = AppAffinityEntity(
        packageName = "com.example.app",
        channelId = "messages",
        opens = 12.5,
        dismissals = 1.0,
        score = 0.92,
        updatedAt = 4000L,
    )

    private fun sampleSenderAffinity() = SenderAffinityEntity(
        packageName = "com.google.android.apps.messaging",
        channelId = "messages",
        senderId = "bank",
        opens = 0.0,
        dismissals = 8.0,
        score = 0.0,
        updatedAt = 5000L,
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
