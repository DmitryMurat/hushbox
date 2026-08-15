package com.hushbox.app.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppWhitelistRuleRepositoryImplTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: AppWhitelistRuleRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = AppWhitelistRuleRepositoryImpl(
            database.appRuleDao(),
            database.notificationDao(),
            database.notificationFeatureDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `findEnabledRulePriority is null when no rule was created`() = runTest {
        assertNull(repository.findEnabledRulePriority("com.example.app", "messages"))
    }

    @Test
    fun `findEnabledRulePriority returns the priority for an exact enabled channel rule`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", priority = Priority.LOW, enabled = true, createdAt = 1_000))

        assertEquals(Priority.LOW, repository.findEnabledRulePriority("com.example.app", "messages"))
        assertNull(repository.findEnabledRulePriority("com.example.app", "promo"))
    }

    @Test
    fun `findEnabledRulePriority falls back to a null channelId as ALL_CHANNELS_ID`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = AppRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1_000))

        assertEquals(Priority.IMPORTANT, repository.findEnabledRulePriority("com.example.app", null))
    }

    @Test
    fun `a rule with a textPattern only applies when the title or text contains it, case-insensitively`() = runTest {
        repository.upsertRule(
            AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", priority = Priority.IMPORTANT, enabled = true, createdAt = 1_000, textPattern = "КОД"),
        )

        assertNull(repository.findEnabledRulePriority("com.example.app", "messages", title = "Заказ", text = "Собираем"))
        assertEquals(
            Priority.IMPORTANT,
            repository.findEnabledRulePriority("com.example.app", "messages", title = "Ваш код подтверждения", text = null),
        )
        assertEquals(
            Priority.IMPORTANT,
            repository.findEnabledRulePriority("com.example.app", "messages", title = null, text = "код: 1234"),
        )
    }

    @Test
    fun `a rule without a textPattern applies regardless of title and text`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", priority = Priority.IMPORTANT, enabled = true, createdAt = 1_000))

        assertEquals(
            Priority.IMPORTANT,
            repository.findEnabledRulePriority("com.example.app", "messages", title = "anything", text = "at all"),
        )
    }

    @Test
    fun `a rule with a textPattern takes priority over a catch-all rule on the same app plus channel`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", priority = Priority.LOW, enabled = true, createdAt = 1_000))
        repository.upsertRule(
            AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", priority = Priority.IMPORTANT, enabled = true, createdAt = 2_000, textPattern = "код"),
        )

        assertEquals(
            Priority.IMPORTANT,
            repository.findEnabledRulePriority("com.example.app", "messages", title = "Ваш код", text = null),
        )
        assertEquals(Priority.LOW, repository.findEnabledRulePriority("com.example.app", "messages", title = "Другое", text = null))
    }

    @Test
    fun `deleteRule removes only the matching id`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))
        val id = repository.observeRules().first().single().id

        repository.deleteRule(id)

        assertTrue(repository.observeRules().first().isEmpty())
    }

    @Test
    fun `setRuleEnabled flips enabled without deleting the rule`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))
        val id = repository.observeRules().first().single().id

        repository.setRuleEnabled(id, false)

        assertNull(repository.findEnabledRulePriority("com.example.app", "messages"))
        assertEquals(1, repository.observeRules().first().size)
    }

    @Test
    fun `ruleExists is false when no rule was created`() = runTest {
        assertTrue(!repository.ruleExists("com.example.app", "messages", textPattern = null))
    }

    @Test
    fun `ruleExists is true only for the exact packageName plus channelId pair`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))

        assertTrue(repository.ruleExists("com.example.app", "messages", textPattern = null))
        assertTrue(!repository.ruleExists("com.example.app", "promo", textPattern = null))
    }

    @Test
    fun `ruleExists is false for the same app plus channel when the textPattern differs`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))

        assertTrue(!repository.ruleExists("com.example.app", "messages", textPattern = "код"))
    }

    @Test
    fun `ruleExists is true for the same app plus channel when the textPattern matches case-insensitively and trimmed`() = runTest {
        repository.upsertRule(
            AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000, textPattern = "Код"),
        )

        assertTrue(repository.ruleExists("com.example.app", "messages", textPattern = "  код  "))
    }

    @Test
    fun `ruleExists excludes the given id, allowing a rule to be saved unchanged while editing`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))
        val id = repository.observeRules().first().single().id

        assertTrue(!repository.ruleExists("com.example.app", "messages", textPattern = null, excludeId = id))
    }

    @Test
    fun `getChannelsSeenFor returns distinct channels seen for that package only`() = runTest {
        val messageId = database.notificationDao().upsert(sampleNotification(key = "msg-1", packageName = "com.example.app"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = messageId, channelId = "messages"))
        val otherAppId = database.notificationDao().upsert(sampleNotification(key = "other-1", packageName = "com.example.other"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = otherAppId, channelId = "promo"))

        val channels = repository.getChannelsSeenFor("com.example.app")

        assertEquals(listOf("messages"), channels)
    }

    private fun sampleNotification(key: String, packageName: String) = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = 1_000,
    )

    private fun sampleFeatures(notificationId: Long, channelId: String?) = NotificationFeatureEntity(
        notificationId = notificationId,
        appCategory = null,
        channelId = channelId,
        channelImportance = null,
        hasSensitiveKeyword = false,
        hourOfDay = 10,
    )
}
