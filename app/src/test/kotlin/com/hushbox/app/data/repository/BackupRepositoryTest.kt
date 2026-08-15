package com.hushbox.app.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppBlacklistRuleEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppWhitelistRuleEntity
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
        retentionStore = RetentionStore(context)
        processingStateStore = ProcessingStateStore(context)
        repository = BackupRepositoryImpl(
            database.appWhitelistRuleDao(),
            database.appBlacklistRuleDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            retentionStore,
            processingStateStore,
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
        database.appWhitelistRuleDao().upsert(sampleWhitelistRule())

        assertTrue(repository.hasAnyUserData())
    }

    @Test
    fun `buildSnapshot then applySnapshot on a fresh database round trips rules, weights and settings`() = runTest {
        database.appWhitelistRuleDao().upsert(sampleWhitelistRule())
        database.appBlacklistRuleDao().upsert(sampleBlacklistRule())
        database.classifierWeightsDao().upsert(ClassifierWeightsEntity.DEFAULT.copy(wAffinity = 0.42, updatedAt = 123L))
        database.classifierWeightsPairDao().upsert(sampleWeightsPair())
        retentionStore.setRetentionDays(7)
        processingStateStore.setProcessRuleNotifications(false)
        processingStateStore.setShowReadNotifications(true)

        val snapshot = repository.buildSnapshot(now = 999L)

        // "Восстановление" на другую пустую БД тех же стораджей — типичный сценарий переустановки.
        database.appWhitelistRuleDao().deleteAll()
        database.appBlacklistRuleDao().deleteAll()
        database.classifierWeightsPairDao().deleteAll()
        retentionStore.setRetentionDays(30)
        processingStateStore.setProcessRuleNotifications(true)
        processingStateStore.setShowReadNotifications(false)

        repository.applySnapshot(snapshot)

        // id — суррогатный autoIncrement, снапшот его не переносит (см. AppWhitelistRuleDao.replaceAll), сравниваем без него.
        assertEquals(sampleWhitelistRule(), database.appWhitelistRuleDao().observeAll().first().single().copy(id = 0))
        assertEquals(sampleBlacklistRule(), database.appBlacklistRuleDao().observeAll().first().single().copy(id = 0))
        assertEquals(0.42, database.classifierWeightsDao().get()?.wAffinity)
        assertEquals(listOf(sampleWeightsPair()), database.classifierWeightsPairDao().observeAll().first())
        assertEquals(7, retentionStore.retentionDays.value)
        assertEquals(false, processingStateStore.processRuleNotifications.value)
        assertEquals(true, processingStateStore.showReadNotifications.value)
    }

    @Test
    fun `applySnapshot is idempotent — applying the same snapshot twice does not duplicate rules`() = runTest {
        database.appWhitelistRuleDao().upsert(sampleWhitelistRule())
        val snapshot = repository.buildSnapshot(now = 999L)

        repository.applySnapshot(snapshot)
        repository.applySnapshot(snapshot)

        assertEquals(1, database.appWhitelistRuleDao().observeAll().first().size)
    }

    private fun sampleWhitelistRule() = AppWhitelistRuleEntity(
        packageName = "com.example.app",
        channelId = "messages",
        enabled = true,
        createdAt = 1000L,
        textPattern = null,
    )

    private fun sampleBlacklistRule() = AppBlacklistRuleEntity(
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
