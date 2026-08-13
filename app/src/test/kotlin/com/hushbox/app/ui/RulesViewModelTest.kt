package com.hushbox.app.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.repository.AppRuleRepository
import com.hushbox.app.data.repository.AppRuleRepositoryImpl
import com.hushbox.app.notification.Priority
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
class RulesViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: AppRuleRepository
    private lateinit var viewModel: RulesViewModel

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
        repository = AppRuleRepositoryImpl(
            database.appRuleDao(),
            database.notificationDao(),
            database.notificationFeatureDao(),
        )
        viewModel = RulesViewModel(repository)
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
        repository.upsertRule(AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1_000))

        assertTrue(viewModel.isDuplicate(original = null, packageName = "com.example.app", channelId = "messages"))
    }

    @Test
    fun `isDuplicate is false when editing a rule without changing its pair`() = runTest(mainDispatcher) {
        val rule = AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1_000)
        repository.upsertRule(rule)

        assertFalse(viewModel.isDuplicate(original = rule, packageName = "com.example.app", channelId = "messages"))
    }

    @Test
    fun `isDuplicate is true when editing a rule into a pair already used by another rule`() = runTest(mainDispatcher) {
        val editedRule = AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1_000)
        repository.upsertRule(editedRule)
        repository.upsertRule(AppRuleEntity("com.example.app", "promo", enabled = true, createdAt = 2_000))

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
        viewModel.save(original = null, packageName = "com.example.app", channelId = "messages", textPattern = "код")
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals("код", repository.observeRules().first().single().textPattern)
    }

    @Test
    fun `save forces priority to IMPORTANT even when editing a legacy LOW rule`() = runTest(mainDispatcher) {
        val legacyRule = AppRuleEntity("com.example.app", "messages", priority = Priority.LOW, enabled = true, createdAt = 1_000)
        repository.upsertRule(legacyRule)

        viewModel.save(original = legacyRule, packageName = "com.example.app", channelId = "messages")
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(Priority.IMPORTANT, repository.findEnabledRulePriority("com.example.app", "messages"))
    }
}
