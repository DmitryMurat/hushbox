package com.hushbox.app.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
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

/** Зеркало [AppWhitelistRuleRepositoryImplTest] для [AppBlacklistRuleRepository]. */
@RunWith(RobolectricTestRunner::class)
class AppBlacklistRuleRepositoryImplTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: AppBlacklistRuleRepository

    @Before
    fun setUp() {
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
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `isRuleEnabled is false when no rule was created`() = runTest {
        assertFalse(repository.isRuleEnabled("com.example.app", "messages"))
    }

    @Test
    fun `isRuleEnabled is true for an exact enabled channel rule`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))

        assertTrue(repository.isRuleEnabled("com.example.app", "messages"))
        assertFalse(repository.isRuleEnabled("com.example.app", "promo"))
    }

    @Test
    fun `isRuleEnabled falls back to a null channelId as ALL_CHANNELS_ID`() = runTest {
        repository.upsertRule(
            AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = AppRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1_000),
        )

        assertTrue(repository.isRuleEnabled("com.example.app", null))
    }

    @Test
    fun `isRuleEnabled is false when the matching rule is disabled`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = false, createdAt = 1_000))

        assertFalse(repository.isRuleEnabled("com.example.app", "messages"))
    }

    @Test
    fun `isRuleEnabled is false when packageName is null`() = runTest {
        assertFalse(repository.isRuleEnabled(null, "messages"))
    }

    @Test
    fun `findUnconditionalMatchingRule ignores text-pattern rules`() = runTest {
        repository.upsertRule(
            AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.example.app",
                channelId = "messages",
                enabled = true,
                createdAt = 1_000,
                textPattern = "промо",
            ),
        )
        repository.upsertRule(
            AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.example.app",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 1_000,
            ),
        )

        val matched = repository.findUnconditionalMatchingRule("com.example.app", "messages")
        assertEquals(AppRuleEntity.ALL_CHANNELS_ID, matched?.channelId)
        assertEquals(null, matched?.textPattern)
        assertFalse(repository.hasTextPatternRuleCandidate("com.other", "messages"))
        assertTrue(repository.hasTextPatternRuleCandidate("com.example.app", "messages"))
    }

    @Test
    fun `findUnconditionalMatchingRule is null for text-pattern-only package`() = runTest {
        repository.upsertRule(
            AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.example.app",
                channelId = "messages",
                enabled = true,
                createdAt = 1_000,
                textPattern = "промо",
                isNegated = true,
            ),
        )

        assertEquals(null, repository.findUnconditionalMatchingRule("com.example.app", "messages"))
    }

    @Test
    fun `a rule with a textPattern only applies when the title or text contains it, case-insensitively`() = runTest {
        repository.upsertRule(
            AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000, textPattern = "промо"),
        )

        assertFalse(repository.isRuleEnabled("com.example.app", "messages", title = "Доставка", text = "Ваш заказ в пути"))
        assertTrue(repository.isRuleEnabled("com.example.app", "messages", title = "ПРОМОкод недели", text = null))
    }

    @Test
    fun `deleteRule removes only the matching id`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))
        val id = repository.observeRules().first().single().id

        repository.deleteRule(id)

        assertTrue(repository.observeRules().first().isEmpty())
    }

    @Test
    fun `setRuleEnabled flips enabled without deleting the rule`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))
        val id = repository.observeRules().first().single().id

        repository.setRuleEnabled(id, false)

        assertFalse(repository.isRuleEnabled("com.example.app", "messages"))
        assertEquals(1, repository.observeRules().first().size)
    }

    @Test
    fun `ruleExists is false when no rule was created`() = runTest {
        assertFalse(repository.ruleExists("com.example.app", "messages", textPattern = null))
    }

    @Test
    fun `ruleExists is true only for the exact packageName plus channelId pair`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))

        assertTrue(repository.ruleExists("com.example.app", "messages", textPattern = null))
        assertFalse(repository.ruleExists("com.example.app", "promo", textPattern = null))
    }

    @Test
    fun `ruleExists is false for the same app plus channel when the textPattern differs`() = runTest {
        repository.upsertRule(AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000))

        assertFalse(repository.ruleExists("com.example.app", "messages", textPattern = "промо"))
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
