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

    @Test
    fun `matchesEnabled is false when no rule exists`() = runTest {
        assertFalse(dao.matchesEnabled("com.example.app", "messages"))
    }

    @Test
    fun `matchesEnabled is true for an exact enabled channel match`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L))

        assertTrue(dao.matchesEnabled("com.example.app", "messages"))
        assertFalse(dao.matchesEnabled("com.example.app", "promo"))
    }

    @Test
    fun `matchesEnabled is true for any channel when rule is on ALL_CHANNELS_ID`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", AppRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1L))

        assertTrue(dao.matchesEnabled("com.example.app", "messages"))
        assertTrue(dao.matchesEnabled("com.example.app", "promo"))
    }

    @Test
    fun `matchesEnabled is false for a disabled rule`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", "messages", enabled = false, createdAt = 1L))

        assertFalse(dao.matchesEnabled("com.example.app", "messages"))
    }

    @Test
    fun `setEnabled toggles an existing rule without touching others`() = runTest {
        dao.upsert(AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1L))
        dao.upsert(AppRuleEntity("com.example.app", "promo", enabled = true, createdAt = 1L))

        dao.setEnabled("com.example.app", "messages", false)

        assertFalse(dao.matchesEnabled("com.example.app", "messages"))
        assertTrue(dao.matchesEnabled("com.example.app", "promo"))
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
