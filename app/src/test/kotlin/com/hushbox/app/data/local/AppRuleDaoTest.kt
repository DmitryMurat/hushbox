package com.hushbox.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.notification.Priority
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

@RunWith(RobolectricTestRunner::class)
class AppRuleDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var dao: AppRuleDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        dao = database.appRuleDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun priorityFor(packageName: String, channelId: String): Priority? =
        dao.findEnabledCandidates(packageName, channelId).firstOrNull()?.priority

    @Test
    fun `findEnabledCandidates is empty when no rule exists`() = runTest {
        assertNull(priorityFor("com.example.app", "messages"))
    }

    @Test
    fun `findEnabledCandidates returns the priority for an exact enabled channel match`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", "messages", Priority.LOW, enabled = true, createdAt = 1L))

        assertEquals(Priority.LOW, priorityFor("com.example.app", "messages"))
        assertNull(priorityFor("com.example.app", "promo"))
    }

    @Test
    fun `findEnabledCandidates returns the priority for any channel when rule is on ALL_CHANNELS_ID`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", AppRuleEntity.ALL_CHANNELS_ID, Priority.IMPORTANT, enabled = true, createdAt = 1L))

        assertEquals(Priority.IMPORTANT, priorityFor("com.example.app", "messages"))
        assertEquals(Priority.IMPORTANT, priorityFor("com.example.app", "promo"))
    }

    @Test
    fun `findEnabledCandidates orders the exact channel rule before ALL_CHANNELS_ID`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", AppRuleEntity.ALL_CHANNELS_ID, Priority.IMPORTANT, enabled = true, createdAt = 1L))
        dao.upsert(AppRuleEntity("com.example.app", "promo", Priority.LOW, enabled = true, createdAt = 1L))

        assertEquals(Priority.LOW, priorityFor("com.example.app", "promo"))
        assertEquals(Priority.IMPORTANT, priorityFor("com.example.app", "messages"))
    }

    @Test
    fun `findEnabledCandidates is empty for a disabled rule`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", "messages", enabled = false, createdAt = 1L))

        assertNull(priorityFor("com.example.app", "messages"))
    }

    @Test
    fun `findEnabledCandidates carries textPattern through for the caller to match`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", "messages", Priority.IMPORTANT, enabled = true, createdAt = 1L, textPattern = "код"))

        assertEquals("код", dao.findEnabledCandidates("com.example.app", "messages").single().textPattern)
    }

    @Test
    fun `setEnabled toggles an existing rule without touching others`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppRuleEntity("com.example.app", "promo", enabled = true, createdAt = 1L))

        dao.setEnabled("com.example.app", "messages", false)

        assertNull(priorityFor("com.example.app", "messages"))
        assertEquals(Priority.IMPORTANT, priorityFor("com.example.app", "promo"))
    }

    @Test
    fun `delete removes only the matching packageName plus channelId pair`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppRuleEntity("com.example.app", "promo", enabled = true, createdAt = 1L))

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
        dao.upsert(AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L))

        assertTrue(dao.exists("com.example.app", "messages"))
        assertFalse(dao.exists("com.example.app", "promo"))
        assertFalse(dao.exists("com.example.other", "messages"))
    }

    @Test
    fun `exists does not treat ALL_CHANNELS_ID as a wildcard`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", AppRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1L))

        assertTrue(dao.exists("com.example.app", AppRuleEntity.ALL_CHANNELS_ID))
        assertFalse(dao.exists("com.example.app", "messages"))
    }

    @Test
    fun `exists is true for a disabled rule too`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", "messages", enabled = false, createdAt = 1L))

        assertTrue(dao.exists("com.example.app", "messages"))
    }

    @Test
    fun `upsert replaces an existing rule for the same key`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppRuleEntity("com.example.app", "messages", enabled = false, createdAt = 2L))

        val all = dao.observeAll().first()
        assertEquals(1, all.size)
        assertFalse(all.single().enabled)
        assertEquals(2L, all.single().createdAt)
    }
}
