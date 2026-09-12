package com.hushbox.app.notification

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractSeedableBlacklistEntriesTest {

    @Test
    fun `keeps enabled unconditional blacklist including all-channels`() {
        val entries = extractSeedableBlacklistEntries(
            listOf(
                AppRuleEntity(
                    kind = RuleKind.BLACKLIST,
                    packageName = "com.game",
                    channelId = AppRuleEntity.ALL_CHANNELS_ID,
                    enabled = true,
                    createdAt = 1,
                ),
                AppRuleEntity(
                    kind = RuleKind.BLACKLIST,
                    packageName = "com.spam",
                    channelId = "promo",
                    enabled = true,
                    createdAt = 2,
                ),
            ),
        )
        assertEquals(
            listOf("com.game" to "", "com.spam" to "promo"),
            entries,
        )
    }

    @Test
    fun `skips text-pattern disabled whitelist and other kinds`() {
        val entries = extractSeedableBlacklistEntries(
            listOf(
                AppRuleEntity(
                    kind = RuleKind.BLACKLIST,
                    packageName = "com.a",
                    channelId = "c",
                    enabled = true,
                    createdAt = 1,
                    textPattern = "sale",
                ),
                AppRuleEntity(
                    kind = RuleKind.BLACKLIST,
                    packageName = "com.b",
                    channelId = "c",
                    enabled = false,
                    createdAt = 2,
                ),
                AppRuleEntity(
                    kind = RuleKind.WHITELIST,
                    packageName = "com.c",
                    channelId = AppRuleEntity.ALL_CHANNELS_ID,
                    enabled = true,
                    createdAt = 3,
                ),
            ),
        )
        assertTrue(entries.isEmpty())
    }
}

class UnconditionalBlacklistHideSeederTest {

    private val cache = HideDecisionCache()
    private val seeder = UnconditionalBlacklistHideSeeder(cache, NoOpCriticalPackageRepository)

    @Test
    fun `reseed puts HIDE for snapshot entries`() {
        seeder.replaceSnapshot(
            listOf(
                AppRuleEntity(
                    kind = RuleKind.BLACKLIST,
                    packageName = "com.game",
                    channelId = AppRuleEntity.ALL_CHANNELS_ID,
                    enabled = true,
                    createdAt = 1,
                ),
            ),
        )
        seeder.reseed()
        assertEquals(CachedHideDecision.HIDE, cache.get("com.game", AppRuleEntity.ALL_CHANNELS_ID))
    }

    @Test
    fun `SMS packages are not seeded`() {
        val smsRepo = object : com.hushbox.app.data.repository.CriticalPackageRepository by NoOpCriticalPackageRepository {
            override fun cachedLookup(packageName: String?) =
                if (packageName == "com.sms") CriticalAppType.SMS else null
        }
        val smsSeeder = UnconditionalBlacklistHideSeeder(cache, smsRepo)
        smsSeeder.replaceSnapshot(
            listOf(
                AppRuleEntity(
                    kind = RuleKind.BLACKLIST,
                    packageName = "com.sms",
                    channelId = AppRuleEntity.ALL_CHANNELS_ID,
                    enabled = true,
                    createdAt = 1,
                ),
                AppRuleEntity(
                    kind = RuleKind.BLACKLIST,
                    packageName = "com.game",
                    channelId = "ch",
                    enabled = true,
                    createdAt = 2,
                ),
            ),
        )
        smsSeeder.reseed()
        assertEquals(null, cache.get("com.sms", AppRuleEntity.ALL_CHANNELS_ID))
        assertEquals(CachedHideDecision.HIDE, cache.get("com.game", "ch"))
    }
}
