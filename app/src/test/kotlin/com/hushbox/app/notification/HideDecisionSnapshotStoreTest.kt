package com.hushbox.app.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HideDecisionSnapshotStoreTest {

    @Test
    fun `put HIDE mirrors and restore fills cache without loop`() {
        val mirror = HideDecisionSnapshotStore.inMemory()
        val cache = HideDecisionCache(mirror)
        cache.put("com.spam", "promo", CachedHideDecision.HIDE)
        cache.put("com.news", "alerts", CachedHideDecision.SHOW)

        assertTrue(mirror.snapshotKeys().contains(HideDecisionSnapshotStore.encode("com.spam", "promo")))
        assertTrue(!mirror.snapshotKeys().contains(HideDecisionSnapshotStore.encode("com.news", "alerts")))

        val restored = HideDecisionCache()
        mirror.restoreInto(restored)
        assertEquals(CachedHideDecision.HIDE, restored.get("com.spam", "promo"))
        assertNull(restored.get("com.news", "alerts"))
        // putLocal не пишет обратно — ключи снимка те же.
        assertEquals(1, mirror.snapshotKeys().size)
    }

    @Test
    fun `template keys are not mirrored`() {
        val mirror = HideDecisionSnapshotStore.inMemory()
        val cache = HideDecisionCache(mirror)
        cache.put("com.spam", "promo", CachedHideDecision.HIDE, templateId = "t1")
        assertTrue(mirror.snapshotKeys().isEmpty())
    }

    @Test
    fun `invalidateAll clears mirror`() {
        val mirror = HideDecisionSnapshotStore.inMemory()
        val cache = HideDecisionCache(mirror)
        cache.put("com.spam", "promo", CachedHideDecision.HIDE)
        cache.invalidateAll()
        assertTrue(mirror.snapshotKeys().isEmpty())
    }

    @Test
    fun `invalidateFor removes only that channel`() {
        val mirror = HideDecisionSnapshotStore.inMemory()
        val cache = HideDecisionCache(mirror)
        cache.put("com.spam", "promo", CachedHideDecision.HIDE)
        cache.put("com.spam", "other", CachedHideDecision.HIDE)
        cache.invalidateFor("com.spam", "promo")
        assertNull(cache.get("com.spam", "promo"))
        assertEquals(CachedHideDecision.HIDE, cache.get("com.spam", "other"))
        assertEquals(
            setOf(HideDecisionSnapshotStore.encode("com.spam", "other")),
            mirror.snapshotKeys(),
        )
    }

    @Test
    fun `encode decode roundtrip`() {
        val encoded = HideDecisionSnapshotStore.encode("com.app", "ch")
        assertEquals("com.app" to "ch", HideDecisionSnapshotStore.decode(encoded))
        assertEquals("com.app" to "", HideDecisionSnapshotStore.decode(HideDecisionSnapshotStore.encode("com.app", null)))
    }
}
