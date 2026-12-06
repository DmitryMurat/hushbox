package com.hushbox.app.notification

import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.repository.CriticalPackageRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShouldSeedHideFromAffinityTest {

    @Test
    fun `many dismissals and no opens seed hide`() {
        assertTrue(shouldSeedHideFromAffinity(opens = 0.0, dismissals = 12.0))
    }

    @Test
    fun `no history does not seed`() {
        assertFalse(shouldSeedHideFromAffinity(opens = 0.0, dismissals = 0.0))
    }

    @Test
    fun `mostly opens does not seed`() {
        assertFalse(shouldSeedHideFromAffinity(opens = 12.0, dismissals = 0.0))
    }

    @Test
    fun `mixed channel with low confidence does not seed`() {
        // Одинаковые open/dismiss → высокий disagreement, effective conf низкий.
        assertFalse(shouldSeedHideFromAffinity(opens = 8.0, dismissals = 8.0))
    }

    @Test
    fun `few dismissals alone are not enough`() {
        assertFalse(shouldSeedHideFromAffinity(opens = 0.0, dismissals = 2.0))
    }
}

class SeedAffinityRowsTest {

    private val cache = HideDecisionCache()

    @Test
    fun `seeds confident dismiss channel and skips critical packages`() {
        val critical = object : CriticalPackageRepository by NoOpCriticalPackageRepository {
            override fun cachedLookup(packageName: String?) =
                when (packageName) {
                    "com.bank" -> CriticalAppType.BANKING
                    "com.sms" -> CriticalAppType.SMS
                    else -> null
                }
        }
        seedAffinityRows(
            rows = listOf(
                AppAffinityEntity(
                    packageName = "com.spam",
                    channelId = "promo",
                    opens = 0.0,
                    dismissals = 12.0,
                    score = 0.0,
                    updatedAt = 1L,
                ),
                AppAffinityEntity(
                    packageName = "com.bank",
                    channelId = "otp",
                    opens = 0.0,
                    dismissals = 20.0,
                    score = 0.0,
                    updatedAt = 1L,
                ),
                AppAffinityEntity(
                    packageName = "com.sms",
                    channelId = "msg",
                    opens = 0.0,
                    dismissals = 20.0,
                    score = 0.0,
                    updatedAt = 1L,
                ),
                AppAffinityEntity(
                    packageName = "com.news",
                    channelId = "alerts",
                    opens = 5.0,
                    dismissals = 1.0,
                    score = 0.8,
                    updatedAt = 1L,
                ),
            ),
            hideDecisionCache = cache,
            criticalPackageRepository = critical,
        )
        assertEquals(CachedHideDecision.SNOOZE, cache.get("com.spam", "promo"))
        assertNull(cache.get("com.bank", "otp"))
        assertNull(cache.get("com.sms", "msg"))
        assertNull(cache.get("com.news", "alerts"))
    }
}
