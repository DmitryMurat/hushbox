package com.hushbox.app.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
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
            database.appRuleDao(),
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

    private suspend fun persistedRule(packageName: String, channelId: String): AppRuleEntity =
        repository.observeRules().first().single { it.packageName == packageName && it.channelId == channelId }

    @Test
    fun `isDuplicate is false for a new pair`() = runTest(mainDispatcher) {
        assertFalse(viewModel.isDuplicate(original = null, packageName = "com.example.app", channelId = "messages", textPattern = null))
    }

    @Test
    fun `isDuplicate is true when creating a rule for a pair that already exists`() = runTest(mainDispatcher) {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))

        assertTrue(viewModel.isDuplicate(original = null, packageName = "com.example.app", channelId = "messages", textPattern = null))
    }

    @Test
    fun `isDuplicate is false when creating a rule for the same pair but a different textPattern`() = runTest(mainDispatcher) {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))

        assertFalse(viewModel.isDuplicate(original = null, packageName = "com.example.app", channelId = "messages", textPattern = "промо"))
    }

    @Test
    fun `isDuplicate is false when editing a rule without changing its pair`() = runTest(mainDispatcher) {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))
        val rule = persistedRule("com.example.app", "messages")

        assertFalse(viewModel.isDuplicate(original = rule, packageName = "com.example.app", channelId = "messages", textPattern = null))
    }

    @Test
    fun `isDuplicate is true when editing a rule into a pair already used by another rule`() = runTest(mainDispatcher) {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "promo", enabled = true, createdAt = 2_000))
        val editedRule = persistedRule("com.example.app", "messages")

        assertTrue(viewModel.isDuplicate(original = editedRule, packageName = "com.example.app", channelId = "promo", textPattern = null))
    }

    @Test
    fun `save persists a new rule`() = runTest(mainDispatcher) {
        viewModel.save(original = null, packageName = "com.example.app", channelId = "messages")
        mainDispatcher.scheduler.advanceUntilIdle()

        assertTrue(repository.ruleExists("com.example.app", "messages", textPattern = null))
    }

    @Test
    fun `save persists the textPattern onto the entity`() = runTest(mainDispatcher) {
        viewModel.save(original = null, packageName = "com.example.app", channelId = "messages", textPattern = "промо")
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals("промо", repository.observeRules().first().single().textPattern)
    }

    @Test
    fun `save with a different textPattern adds a second rule instead of replacing the first`() = runTest(mainDispatcher) {
        viewModel.save(original = null, packageName = "com.example.app", channelId = "messages")
        mainDispatcher.scheduler.advanceUntilIdle()

        viewModel.save(original = null, packageName = "com.example.app", channelId = "messages", textPattern = "промо")
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(2, repository.observeRules().first().size)
    }

    @Test
    fun `isCriticalPackage delegates to CriticalPackageRepository`() = runTest(mainDispatcher) {
        // Seed-данные critical_packages вставляются Migrations.seedDefaultCriticalPackages из
        // RoomDatabase.Callback.onCreate в реальном приложении, а не при создании свежей in-memory
        // тестовой БД — заводим запись напрямую через DAO.
        database.criticalPackageDao().upsert(CriticalPackageEntity("ru.example.bank", CriticalAppType.BANKING))

        assertTrue(viewModel.isCriticalPackage("ru.example.bank"))
        assertFalse(viewModel.isCriticalPackage("com.example.app"))
    }

    @Test
    fun `save moves an existing rule to a new package or channel`() = runTest(mainDispatcher) {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = false, createdAt = 1_000))
        val original = persistedRule("com.example.app", "messages")

        viewModel.save(original = original, packageName = "com.example.app", channelId = "promo")
        mainDispatcher.scheduler.advanceUntilIdle()

        assertFalse(repository.ruleExists("com.example.app", "messages", textPattern = null))
        assertTrue(repository.ruleExists("com.example.app", "promo", textPattern = null))
        assertFalse(repository.isRuleEnabled("com.example.app", "promo"))
    }

    @Test
    fun `delete then restore brings the rule back with the same id`() = runTest(mainDispatcher) {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))
        val rule = persistedRule("com.example.app", "messages")

        viewModel.delete(rule)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertTrue(repository.observeRules().first().isEmpty())

        viewModel.restore(rule)
        mainDispatcher.scheduler.advanceUntilIdle()

        val restored = repository.observeRules().first()
        assertEquals(1, restored.size)
        assertEquals(rule.id, restored.single().id)
    }
}
