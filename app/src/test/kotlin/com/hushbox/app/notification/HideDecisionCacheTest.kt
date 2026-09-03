package com.hushbox.app.notification

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

class HideDecisionCacheTest {

    private val cache = HideDecisionCache()

    @Test
    fun `put and get round-trip by package and channel`() {
        cache.put("com.chat", "msgs", CachedHideDecision.HIDE)
        assertEquals(CachedHideDecision.HIDE, cache.get("com.chat", "msgs"))
        assertNull(cache.get("com.chat", "other"))
    }

    @Test
    fun `templateId is part of the key`() {
        cache.put("com.chat", "msgs", CachedHideDecision.HIDE, templateId = "tpl-a")
        assertEquals(CachedHideDecision.HIDE, cache.get("com.chat", "msgs", "tpl-a"))
        assertNull(cache.get("com.chat", "msgs", "tpl-b"))
    }

    @Test
    fun `invalidateAll clears everything`() {
        cache.put("com.chat", "msgs", CachedHideDecision.SHOW)
        cache.invalidateAll()
        assertNull(cache.get("com.chat", "msgs"))
    }
}

@RunWith(RobolectricTestRunner::class)
class NotificationHideFastPathTest {

    private val cache = HideDecisionCache()
    private lateinit var quietMode: QuietModeStateStore
    private lateinit var fastPath: NotificationHideFastPath

    private fun gate(
        isBlacklisted: Boolean = false,
        isEmergency: Boolean = false,
        isCritical: Boolean = false,
        isCallOrAlarm: Boolean = false,
        rawRulePriority: Priority? = null,
        blacklistText: Boolean = false,
        whitelistText: Boolean = false,
    ) = PostedNotificationGateResult(
        isSystemNotification = false,
        isCriticalPackage = isCritical,
        isEmergencyPackage = isEmergency,
        isCallOrAlarmCategory = isCallOrAlarm,
        rawRulePriority = rawRulePriority,
        isBlacklisted = isBlacklisted,
        matchedRuleId = null,
        matchedBlacklistHasTextPattern = blacklistText,
        matchedWhitelistHasTextPattern = whitelistText,
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        quietMode = QuietModeStateStore(context, cache)
        fastPath = NotificationHideFastPath(cache, quietMode)
    }

    @Test
    fun `blacklist without text pattern is early hide and cacheable`() {
        val outcome = fastPath.resolve("com.spam", "ch", gate(isBlacklisted = true))
        assertTrue(outcome is NotificationHideFastPath.Outcome.Hide)
        assertEquals(CachedHideDecision.HIDE, cache.get("com.spam", "ch"))
    }

    @Test
    fun `blacklist with text pattern is early hide but not cached`() {
        val outcome = fastPath.resolve("com.spam", "ch", gate(isBlacklisted = true, blacklistText = true))
        assertTrue(outcome is NotificationHideFastPath.Outcome.Hide)
        assertNull(cache.get("com.spam", "ch"))
    }

    @Test
    fun `blacklist beats critical package`() {
        val outcome = fastPath.resolve(
            "com.bank",
            "otp",
            gate(isBlacklisted = true, isCritical = true),
        )
        assertTrue(outcome is NotificationHideFastPath.Outcome.Hide)
    }

    @Test
    fun `emergency beats blacklist`() {
        val outcome = fastPath.resolve(
            "com.wea",
            "alert",
            gate(isBlacklisted = true, isEmergency = true),
        )
        assertTrue(outcome is NotificationHideFastPath.Outcome.Show)
    }

    @Test
    fun `cached hide is returned on second resolve`() {
        cache.put("com.chat", "msgs", CachedHideDecision.HIDE)
        val outcome = fastPath.resolve("com.chat", "msgs", gate())
        assertTrue(outcome is NotificationHideFastPath.Outcome.Hide)
    }

    @Test
    fun `rememberDecision stores package and template keys`() {
        fastPath.rememberDecision("com.chat", "msgs", shouldHide = true, templateId = "t1")
        assertEquals(CachedHideDecision.HIDE, cache.get("com.chat", "msgs"))
        assertEquals(CachedHideDecision.HIDE, cache.get("com.chat", "msgs", "t1"))
    }
}
