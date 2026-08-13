package com.hushbox.app.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppBlacklistRuleEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.AppBlacklistRuleRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.notification.CriticalAppType
import kotlinx.coroutines.Dispatchers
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

@RunWith(RobolectricTestRunner::class)
class BlacklistRulesViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: AppBlacklistRuleRepository
    private lateinit var viewModel: BlacklistRulesViewModel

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
        repository = AppBlacklistRuleRepositoryImpl(
            database.appBlacklistRuleDao(),
            database.notificationDao(),
            database.notificationFeatureDao(),
        )
        viewModel = BlacklistRulesViewModel(repository, CriticalPackageRepositoryImpl(database.criticalPackageDao()))
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `isDuplicate is false for a new pair`() = runTest(mainDispatcher) {
        assertFalse(viewModel.isDuplicate(original = null, packageName = "com.example.app", channelId = "messages"))
    }

    @Test
    fun `isDuplicate is true when creating a rule for a pair that already exists`() = runTest(mainDispatcher) {
        repository.upsertRule(AppBlacklistRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1_000))

        assertTrue(viewModel.isDuplicate(original = null, packageName = "com.example.app", channelId = "messages"))
    }

    @Test
    fun `isDuplicate is false when editing a rule without changing its pair`() = runTest(mainDispatcher) {
        val rule = AppBlacklistRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1_000)
        repository.upsertRule(rule)

        assertFalse(viewModel.isDuplicate(original = rule, packageName = "com.example.app", channelId = "messages"))
    }

    @Test
    fun `isDuplicate is true when editing a rule into a pair already used by another rule`() = runTest(mainDispatcher) {
        val editedRule = AppBlacklistRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1_000)
        repository.upsertRule(editedRule)
        repository.upsertRule(AppBlacklistRuleEntity("com.example.app", "promo", enabled = true, createdAt = 2_000))

        assertTrue(viewModel.isDuplicate(original = editedRule, packageName = "com.example.app", channelId = "promo"))
    }

    @Test
    fun `save persists a new rule`() = runTest(mainDispatcher) {
        viewModel.save(original = null, packageName = "com.example.app", channelId = "messages")
        mainDispatcher.scheduler.advanceUntilIdle()

        assertTrue(repository.ruleExists("com.example.app", "messages"))
    }

    @Test
    fun `save persists the textPattern onto the entity`() = runTest(mainDispatcher) {
        viewModel.save(original = null, packageName = "com.example.app", channelId = "messages", textPattern = "промо")
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals("промо", repository.observeRules().first().single().textPattern)
    }

    @Test
    fun `isCriticalPackage delegates to CriticalPackageRepository`() = runTest(mainDispatcher) {
        // Seed-данные critical_packages вставляются Room-миграцией (MIGRATION_16_17), а не при
        // создании свежей in-memory БД — заводим запись напрямую через DAO.
        database.criticalPackageDao().upsert(CriticalPackageEntity("ru.example.bank", CriticalAppType.BANKING))

        assertTrue(viewModel.isCriticalPackage("ru.example.bank"))
        assertFalse(viewModel.isCriticalPackage("com.example.app"))
    }

    @Test
    fun `save moves an existing rule to a new package or channel`() = runTest(mainDispatcher) {
        val original = AppBlacklistRuleEntity("com.example.app", "messages", enabled = false, createdAt = 1_000)
        repository.upsertRule(original)

        viewModel.save(original = original, packageName = "com.example.app", channelId = "promo")
        mainDispatcher.scheduler.advanceUntilIdle()

        assertFalse(repository.ruleExists("com.example.app", "messages"))
        assertTrue(repository.ruleExists("com.example.app", "promo"))
        assertFalse(repository.isRuleEnabled("com.example.app", "promo"))
    }
}
