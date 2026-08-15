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

/** Покрывает [AppRuleDao] на объединённой таблице `app_rules` для обоих [RuleKind] — сценарии
 *  унаследованы от прежних раздельных AppWhitelistRuleDaoTest/AppBlacklistRuleDaoTest (по одному
 *  набору на kind, где поведение отличается — например priority есть только у WHITELIST), плюс
 *  новый сценарий на изоляцию kind друг от друга, невозможный при физически раздельных таблицах. */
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

    private fun whitelistRule(
        packageName: String,
        channelId: String,
        priority: Priority = Priority.IMPORTANT,
        enabled: Boolean = true,
        createdAt: Long = 1L,
        textPattern: String? = null,
        id: Long = 0,
    ) = AppRuleEntity(
        id = id,
        kind = RuleKind.WHITELIST,
        packageName = packageName,
        channelId = channelId,
        priority = priority,
        enabled = enabled,
        createdAt = createdAt,
        textPattern = textPattern,
    )

    private fun blacklistRule(
        packageName: String,
        channelId: String,
        enabled: Boolean = true,
        createdAt: Long = 1L,
        textPattern: String? = null,
        id: Long = 0,
    ) = AppRuleEntity(
        id = id,
        kind = RuleKind.BLACKLIST,
        packageName = packageName,
        channelId = channelId,
        enabled = enabled,
        createdAt = createdAt,
        textPattern = textPattern,
    )

    private suspend fun priorityFor(packageName: String, channelId: String): Priority? =
        dao.findEnabledCandidates(RuleKind.WHITELIST, packageName, channelId).firstOrNull()?.priority

    private suspend fun idOf(kind: RuleKind, packageName: String, channelId: String): Long =
        dao.findByAppChannel(kind, packageName, channelId).single().id

    // --- WHITELIST: findEnabledCandidates -------------------------------------------------

    @Test
    fun `findEnabledCandidates is empty when no rule exists`() = runTest {
        assertNull(priorityFor("com.example.app", "messages"))
    }

    @Test
    fun `findEnabledCandidates returns the priority for an exact enabled channel match`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages", priority = Priority.LOW))

        assertEquals(Priority.LOW, priorityFor("com.example.app", "messages"))
        assertNull(priorityFor("com.example.app", "promo"))
    }

    @Test
    fun `findEnabledCandidates returns the priority for any channel when rule is on ALL_CHANNELS_ID`() = runTest {
        dao.upsert(whitelistRule("com.example.app", AppRuleEntity.ALL_CHANNELS_ID, priority = Priority.IMPORTANT))

        assertEquals(Priority.IMPORTANT, priorityFor("com.example.app", "messages"))
        assertEquals(Priority.IMPORTANT, priorityFor("com.example.app", "promo"))
    }

    @Test
    fun `findEnabledCandidates orders the exact channel rule before ALL_CHANNELS_ID`() = runTest {
        dao.upsert(whitelistRule("com.example.app", AppRuleEntity.ALL_CHANNELS_ID, priority = Priority.IMPORTANT))
        dao.upsert(whitelistRule("com.example.app", "promo", priority = Priority.LOW))

        assertEquals(Priority.LOW, priorityFor("com.example.app", "promo"))
        assertEquals(Priority.IMPORTANT, priorityFor("com.example.app", "messages"))
    }

    @Test
    fun `findEnabledCandidates orders a rule with textPattern before a catch-all rule on the same channel`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages", priority = Priority.IMPORTANT, createdAt = 1L))
        dao.upsert(whitelistRule("com.example.app", "messages", priority = Priority.LOW, createdAt = 2L, textPattern = "код"))

        val candidates = dao.findEnabledCandidates(RuleKind.WHITELIST, "com.example.app", "messages")

        assertEquals(2, candidates.size)
        assertEquals("код", candidates.first().textPattern)
    }

    @Test
    fun `findEnabledCandidates is empty for a disabled rule`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages", enabled = false))

        assertNull(priorityFor("com.example.app", "messages"))
    }

    @Test
    fun `findEnabledCandidates carries textPattern through for the caller to match`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages", priority = Priority.IMPORTANT, textPattern = "код"))

        assertEquals("код", dao.findEnabledCandidates(RuleKind.WHITELIST, "com.example.app", "messages").single().textPattern)
    }

    // --- BLACKLIST: findEnabledCandidates (priority не задействован) -----------------------

    @Test
    fun `findEnabledCandidates for BLACKLIST is empty when no rule exists`() = runTest {
        assertTrue(dao.findEnabledCandidates(RuleKind.BLACKLIST, "com.example.app", "messages").isEmpty())
    }

    @Test
    fun `findEnabledCandidates for BLACKLIST returns an exact enabled channel match`() = runTest {
        dao.upsert(blacklistRule("com.example.app", "messages"))

        assertEquals("messages", dao.findEnabledCandidates(RuleKind.BLACKLIST, "com.example.app", "messages").single().channelId)
        assertTrue(dao.findEnabledCandidates(RuleKind.BLACKLIST, "com.example.app", "promo").isEmpty())
    }

    @Test
    fun `findEnabledCandidates for BLACKLIST returns the rule for any channel when it is on ALL_CHANNELS_ID`() = runTest {
        dao.upsert(blacklistRule("com.example.app", AppRuleEntity.ALL_CHANNELS_ID))

        assertEquals(1, dao.findEnabledCandidates(RuleKind.BLACKLIST, "com.example.app", "messages").size)
        assertEquals(1, dao.findEnabledCandidates(RuleKind.BLACKLIST, "com.example.app", "promo").size)
    }

    @Test
    fun `findEnabledCandidates for BLACKLIST is empty for a disabled rule`() = runTest {
        dao.upsert(blacklistRule("com.example.app", "messages", enabled = false))

        assertTrue(dao.findEnabledCandidates(RuleKind.BLACKLIST, "com.example.app", "messages").isEmpty())
    }

    // --- kind isolation (новый сценарий, невозможный при раздельных таблицах) --------------

    @Test
    fun `WHITELIST and BLACKLIST rules for the same app plus channel do not interfere with each other`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages", priority = Priority.IMPORTANT))
        dao.upsert(blacklistRule("com.example.app", "messages"))

        val whitelistCandidates = dao.findEnabledCandidates(RuleKind.WHITELIST, "com.example.app", "messages")
        val blacklistCandidates = dao.findEnabledCandidates(RuleKind.BLACKLIST, "com.example.app", "messages")

        assertEquals(1, whitelistCandidates.size)
        assertEquals(RuleKind.WHITELIST, whitelistCandidates.single().kind)
        assertEquals(1, blacklistCandidates.size)
        assertEquals(RuleKind.BLACKLIST, blacklistCandidates.single().kind)
    }

    @Test
    fun `observeAll only returns rows for the requested kind`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages"))
        dao.upsert(blacklistRule("com.example.app", "messages"))
        dao.upsert(blacklistRule("com.example.other", "promo"))

        assertEquals(1, dao.observeAll(RuleKind.WHITELIST).first().size)
        assertEquals(2, dao.observeAll(RuleKind.BLACKLIST).first().size)
    }

    @Test
    fun `deleteAll for one kind does not remove rows of the other kind`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages"))
        dao.upsert(blacklistRule("com.example.app", "messages"))

        dao.deleteAll(RuleKind.WHITELIST)

        assertTrue(dao.observeAll(RuleKind.WHITELIST).first().isEmpty())
        assertEquals(1, dao.observeAll(RuleKind.BLACKLIST).first().size)
    }

    @Test
    fun `findByAppChannel is scoped to the given kind`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages"))
        dao.upsert(blacklistRule("com.example.app", "messages"))

        assertEquals(1, dao.findByAppChannel(RuleKind.WHITELIST, "com.example.app", "messages").size)
        assertEquals(1, dao.findByAppChannel(RuleKind.BLACKLIST, "com.example.app", "messages").size)
    }

    // --- setEnabled / delete ----------------------------------------------------------------

    @Test
    fun `setEnabled toggles an existing rule by id without touching others`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages"))
        dao.upsert(whitelistRule("com.example.app", "promo"))
        val messagesId = idOf(RuleKind.WHITELIST, "com.example.app", "messages")

        dao.setEnabled(messagesId, false)

        assertNull(priorityFor("com.example.app", "messages"))
        assertEquals(Priority.IMPORTANT, priorityFor("com.example.app", "promo"))
    }

    @Test
    fun `delete removes only the matching id`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages"))
        dao.upsert(whitelistRule("com.example.app", "promo"))
        val messagesId = idOf(RuleKind.WHITELIST, "com.example.app", "messages")

        dao.delete(messagesId)

        val remaining = dao.observeAll(RuleKind.WHITELIST).first()
        assertEquals(1, remaining.size)
        assertEquals("promo", remaining.single().channelId)
    }

    // --- findByAppChannel ---------------------------------------------------------------------

    @Test
    fun `findByAppChannel is empty when no rule matches the pair`() = runTest {
        assertTrue(dao.findByAppChannel(RuleKind.WHITELIST, "com.example.app", "messages").isEmpty())
    }

    @Test
    fun `findByAppChannel returns only rules for the exact packageName plus channelId pair`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages"))

        assertEquals(1, dao.findByAppChannel(RuleKind.WHITELIST, "com.example.app", "messages").size)
        assertTrue(dao.findByAppChannel(RuleKind.WHITELIST, "com.example.app", "promo").isEmpty())
        assertTrue(dao.findByAppChannel(RuleKind.WHITELIST, "com.example.other", "messages").isEmpty())
    }

    @Test
    fun `findByAppChannel does not treat ALL_CHANNELS_ID as a wildcard`() = runTest {
        dao.upsert(whitelistRule("com.example.app", AppRuleEntity.ALL_CHANNELS_ID))

        assertEquals(1, dao.findByAppChannel(RuleKind.WHITELIST, "com.example.app", AppRuleEntity.ALL_CHANNELS_ID).size)
        assertTrue(dao.findByAppChannel(RuleKind.WHITELIST, "com.example.app", "messages").isEmpty())
    }

    @Test
    fun `findByAppChannel returns multiple rules with different textPattern for the same app plus channel`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages"))
        dao.upsert(whitelistRule("com.example.app", "messages", createdAt = 2L, textPattern = "код"))

        assertEquals(2, dao.findByAppChannel(RuleKind.WHITELIST, "com.example.app", "messages").size)
    }

    @Test
    fun `findByAppChannel excludes the given id`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages"))
        val id = idOf(RuleKind.WHITELIST, "com.example.app", "messages")

        assertTrue(dao.findByAppChannel(RuleKind.WHITELIST, "com.example.app", "messages", excludeId = id).isEmpty())
    }

    @Test
    fun `findByAppChannel returns a disabled rule too`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages", enabled = false))

        assertEquals(1, dao.findByAppChannel(RuleKind.WHITELIST, "com.example.app", "messages").size)
    }

    // --- upsert / replaceAll -------------------------------------------------------------------

    @Test
    fun `upsert with an explicit id replaces that exact row`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages"))
        val id = idOf(RuleKind.WHITELIST, "com.example.app", "messages")

        dao.upsert(whitelistRule("com.example.app", "messages", enabled = false, createdAt = 2L, id = id))

        val all = dao.observeAll(RuleKind.WHITELIST).first()
        assertEquals(1, all.size)
        assertEquals(id, all.single().id)
        assertFalse(all.single().enabled)
        assertEquals(2L, all.single().createdAt)
    }

    @Test
    fun `upsert without an id creates a second rule for the same app plus channel`() = runTest {
        dao.upsert(whitelistRule("com.example.app", "messages"))
        dao.upsert(whitelistRule("com.example.app", "messages", createdAt = 2L, textPattern = "код"))

        assertEquals(2, dao.observeAll(RuleKind.WHITELIST).first().size)
    }

    @Test
    fun `replaceAll wipes existing rules of that kind and inserts the new set, leaving the other kind untouched`() = runTest {
        dao.upsert(whitelistRule("com.example.stale", "messages"))
        dao.upsert(blacklistRule("com.example.app", "messages"))

        dao.replaceAll(
            RuleKind.WHITELIST,
            listOf(
                whitelistRule("com.example.app", "messages", createdAt = 2L),
                whitelistRule("com.example.app", "promo", createdAt = 3L),
            ),
        )

        val whitelistRules = dao.observeAll(RuleKind.WHITELIST).first()
        assertEquals(2, whitelistRules.size)
        assertTrue(whitelistRules.none { it.packageName == "com.example.stale" })
        assertEquals(1, dao.observeAll(RuleKind.BLACKLIST).first().size)
    }

    @Test
    fun `replaceAll is idempotent when called twice with the same content`() = runTest {
        val rules = listOf(whitelistRule("com.example.app", "messages"))

        dao.replaceAll(RuleKind.WHITELIST, rules)
        dao.replaceAll(RuleKind.WHITELIST, rules)

        assertEquals(1, dao.observeAll(RuleKind.WHITELIST).first().size)
    }
}
