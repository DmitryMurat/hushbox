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

    @Test
    fun `findEnabledCandidates is empty when no rule exists`() = runTest {
        assertTrue(dao.findEnabledCandidates("com.example.app", "messages").isEmpty())
    }

    @Test
    fun `findEnabledCandidates returns an exact enabled channel match`() = runTest {
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L))

        assertEquals("messages", dao.findEnabledCandidates("com.example.app", "messages").single().channelId)
        assertTrue(dao.findEnabledCandidates("com.example.app", "promo").isEmpty())
    }

    @Test
    fun `findEnabledCandidates returns the rule for any channel when it is on ALL_CHANNELS_ID`() = runTest {
        dao.upsert(AppBlacklistRuleEntity("com.example.app", AppBlacklistRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1L))

        assertEquals(1, dao.findEnabledCandidates("com.example.app", "messages").size)
        assertEquals(1, dao.findEnabledCandidates("com.example.app", "promo").size)
    }

    @Test
    fun `findEnabledCandidates orders the exact channel rule before ALL_CHANNELS_ID`() = runTest {
        dao.upsert(AppBlacklistRuleEntity("com.example.app", AppBlacklistRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1L))
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "promo", enabled = true, createdAt = 1L))

        val candidates = dao.findEnabledCandidates("com.example.app", "promo")
        assertEquals(2, candidates.size)
        assertEquals("promo", candidates.first().channelId)
    }

    @Test
    fun `findEnabledCandidates is empty for a disabled rule`() = runTest {
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "messages", enabled = false, createdAt = 1L))

        assertTrue(dao.findEnabledCandidates("com.example.app", "messages").isEmpty())
    }

    @Test
    fun `findEnabledCandidates carries textPattern through for the caller to match`() = runTest {
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L, textPattern = "промо"))

        assertEquals("промо", dao.findEnabledCandidates("com.example.app", "messages").single().textPattern)
    }

    @Test
    fun `setEnabled toggles an existing rule without touching others`() = runTest {
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "promo", enabled = true, createdAt = 1L))

        dao.setEnabled("com.example.app", "messages", false)

        assertTrue(dao.findEnabledCandidates("com.example.app", "messages").isEmpty())
        assertEquals(1, dao.findEnabledCandidates("com.example.app", "promo").size)
    }

    @Test
    fun `delete removes only the matching packageName plus channelId pair`() = runTest {
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "promo", enabled = true, createdAt = 1L))

        dao.delete("com.example.app", "messages")

        val remaining = dao.observeAll().first()
        assertEquals(1, remaining.size)
        assertEquals("promo", remaining.single().channelId)
    }

    @Test
    fun `exists is false when no rule matches the pair`() = runTest {
        assertFalse(dao.exists("com.example.app", "messages"))
    }

    @Test
    fun `exists is true only for an exact packageName plus channelId pair`() = runTest {
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L))

        assertTrue(dao.exists("com.example.app", "messages"))
        assertFalse(dao.exists("com.example.app", "promo"))
        assertFalse(dao.exists("com.example.other", "messages"))
    }

    @Test
    fun `exists does not treat ALL_CHANNELS_ID as a wildcard`() = runTest {
        dao.upsert(AppBlacklistRuleEntity("com.example.app", AppBlacklistRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1L))

        assertTrue(dao.exists("com.example.app", AppBlacklistRuleEntity.ALL_CHANNELS_ID))
        assertFalse(dao.exists("com.example.app", "messages"))
    }

    @Test
    fun `exists is true for a disabled rule too`() = runTest {
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "messages", enabled = false, createdAt = 1L))

        assertTrue(dao.exists("com.example.app", "messages"))
    }

    @Test
    fun `upsert replaces an existing rule for the same key`() = runTest {
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppBlacklistRuleEntity("com.example.app", "messages", enabled = false, createdAt = 2L))

        val all = dao.observeAll().first()
        assertEquals(1, all.size)
        assertFalse(all.single().enabled)
        assertEquals(2L, all.single().createdAt)
    }
}
