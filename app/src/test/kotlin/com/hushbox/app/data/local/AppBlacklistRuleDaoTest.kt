package com.hushbox.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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

/** Зеркало [AppRuleDaoTest] для [AppBlacklistRuleDao]. */
@RunWith(RobolectricTestRunner::class)
class AppBlacklistRuleDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var dao: AppBlacklistRuleDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        dao = database.appBlacklistRuleDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun idOf(packageName: String, channelId: String): Long =
        dao.findByAppChannel(packageName, channelId).single().id

    @Test
    fun `findEnabledCandidates is empty when no rule exists`() = runTest {
        assertTrue(dao.findEnabledCandidates("com.example.app", "messages").isEmpty())
    }

    @Test
    fun `findEnabledCandidates returns an exact enabled channel match`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L))

        assertEquals("messages", dao.findEnabledCandidates("com.example.app", "messages").single().channelId)
        assertTrue(dao.findEnabledCandidates("com.example.app", "promo").isEmpty())
    }

    @Test
    fun `findEnabledCandidates returns the rule for any channel when it is on ALL_CHANNELS_ID`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = AppBlacklistRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1L))

        assertEquals(1, dao.findEnabledCandidates("com.example.app", "messages").size)
        assertEquals(1, dao.findEnabledCandidates("com.example.app", "promo").size)
    }

    @Test
    fun `findEnabledCandidates orders the exact channel rule before ALL_CHANNELS_ID`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = AppBlacklistRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1L))
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "promo", enabled = true, createdAt = 1L))

        val candidates = dao.findEnabledCandidates("com.example.app", "promo")
        assertEquals(2, candidates.size)
        assertEquals("promo", candidates.first().channelId)
    }

    @Test
    fun `findEnabledCandidates orders a rule with textPattern before a catch-all rule on the same channel`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 2L, textPattern = "промо"))

        val candidates = dao.findEnabledCandidates("com.example.app", "messages")

        assertEquals(2, candidates.size)
        assertEquals("промо", candidates.first().textPattern)
    }

    @Test
    fun `findEnabledCandidates is empty for a disabled rule`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = false, createdAt = 1L))

        assertTrue(dao.findEnabledCandidates("com.example.app", "messages").isEmpty())
    }

    @Test
    fun `findEnabledCandidates carries textPattern through for the caller to match`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L, textPattern = "промо"))

        assertEquals("промо", dao.findEnabledCandidates("com.example.app", "messages").single().textPattern)
    }

    @Test
    fun `setEnabled toggles an existing rule by id without touching others`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "promo", enabled = true, createdAt = 1L))
        val messagesId = idOf("com.example.app", "messages")

        dao.setEnabled(messagesId, false)

        assertTrue(dao.findEnabledCandidates("com.example.app", "messages").isEmpty())
        assertEquals(1, dao.findEnabledCandidates("com.example.app", "promo").size)
    }

    @Test
    fun `delete removes only the matching id`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "promo", enabled = true, createdAt = 1L))
        val messagesId = idOf("com.example.app", "messages")

        dao.delete(messagesId)

        val remaining = dao.observeAll().first()
        assertEquals(1, remaining.size)
        assertEquals("promo", remaining.single().channelId)
    }

    @Test
    fun `findByAppChannel is empty when no rule matches the pair`() = runTest {
        assertTrue(dao.findByAppChannel("com.example.app", "messages").isEmpty())
    }

    @Test
    fun `findByAppChannel returns only rules for the exact packageName plus channelId pair`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L))

        assertEquals(1, dao.findByAppChannel("com.example.app", "messages").size)
        assertTrue(dao.findByAppChannel("com.example.app", "promo").isEmpty())
        assertTrue(dao.findByAppChannel("com.example.other", "messages").isEmpty())
    }

    @Test
    fun `findByAppChannel does not treat ALL_CHANNELS_ID as a wildcard`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = AppBlacklistRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1L))

        assertEquals(1, dao.findByAppChannel("com.example.app", AppBlacklistRuleEntity.ALL_CHANNELS_ID).size)
        assertTrue(dao.findByAppChannel("com.example.app", "messages").isEmpty())
    }

    @Test
    fun `findByAppChannel returns multiple rules with different textPattern for the same app plus channel`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 2L, textPattern = "промо"))

        assertEquals(2, dao.findByAppChannel("com.example.app", "messages").size)
    }

    @Test
    fun `findByAppChannel excludes the given id`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L))
        val id = idOf("com.example.app", "messages")

        assertTrue(dao.findByAppChannel("com.example.app", "messages", excludeId = id).isEmpty())
    }

    @Test
    fun `findByAppChannel returns a disabled rule too`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = false, createdAt = 1L))

        assertEquals(1, dao.findByAppChannel("com.example.app", "messages").size)
    }

    @Test
    fun `upsert with an explicit id replaces that exact row`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L))
        val id = idOf("com.example.app", "messages")

        dao.upsert(AppBlacklistRuleEntity(id = id, packageName = "com.example.app", channelId = "messages", enabled = false, createdAt = 2L))

        val all = dao.observeAll().first()
        assertEquals(1, all.size)
        assertEquals(id, all.single().id)
        assertFalse(all.single().enabled)
        assertEquals(2L, all.single().createdAt)
    }

    @Test
    fun `upsert without an id creates a second rule for the same app plus channel`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 2L, textPattern = "промо"))

        assertEquals(2, dao.observeAll().first().size)
    }

    @Test
    fun `replaceAll wipes existing rules and inserts the new set`() = runTest {
        dao.upsert(AppBlacklistRuleEntity(packageName = "com.example.stale", channelId = "messages", enabled = true, createdAt = 1L))

        dao.replaceAll(
            listOf(
                AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 2L),
                AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "promo", enabled = true, createdAt = 3L),
            ),
        )

        val all = dao.observeAll().first()
        assertEquals(2, all.size)
        assertTrue(all.none { it.packageName == "com.example.stale" })
    }

    @Test
    fun `replaceAll is idempotent when called twice with the same content`() = runTest {
        val rules = listOf(AppBlacklistRuleEntity(packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1L))

        dao.replaceAll(rules)
        dao.replaceAll(rules)

        assertEquals(1, dao.observeAll().first().size)
    }
}
