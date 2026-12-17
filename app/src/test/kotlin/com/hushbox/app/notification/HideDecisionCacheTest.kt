package com.hushbox.app.notification

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.quietModeStateStore
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.testApplicationScope
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

class HideDecisionCacheTest {

    private val cache = HideDecisionCache()

    @Test
    fun `getForPeekHide falls back to all-channels HIDE`() {
        cache.put("com.game", AppRuleEntity.ALL_CHANNELS_ID, CachedHideDecision.HIDE)
        assertEquals(CachedHideDecision.HIDE, cache.getForPeekHide("com.game", "events"))
        assertNull(cache.get("com.game", "events"))
    }

    @Test
    fun `getForPeekHide prefers exact channel over all-channels fallback`() {
        cache.put("com.game", AppRuleEntity.ALL_CHANNELS_ID, CachedHideDecision.HIDE)
        cache.put("com.game", "events", CachedHideDecision.SHOW)
        assertEquals(CachedHideDecision.SHOW, cache.getForPeekHide("com.game", "events"))
    }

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

    @Test
    fun `invalidateFor clears package-channel and template keys only`() {
        cache.put("com.chat", "msgs", CachedHideDecision.HIDE)
        cache.put("com.chat", "msgs", CachedHideDecision.HIDE, templateId = "tpl-a")
        cache.put("com.chat", "other", CachedHideDecision.SHOW)
        cache.put("com.spam", "promo", CachedHideDecision.HIDE)

        cache.invalidateFor("com.chat", "msgs")

        assertNull(cache.get("com.chat", "msgs"))
        assertNull(cache.get("com.chat", "msgs", "tpl-a"))
        assertEquals(CachedHideDecision.SHOW, cache.get("com.chat", "other"))
        assertEquals(CachedHideDecision.HIDE, cache.get("com.spam", "promo"))
    }

    @Test
    fun `invalidateFor does not treat channel name as a string prefix`() {
        cache.put("com.app", "chan", CachedHideDecision.HIDE)
        cache.put("com.app", "channel", CachedHideDecision.SHOW)

        cache.invalidateFor("com.app", "chan")

        assertNull(cache.get("com.app", "chan"))
        assertEquals(CachedHideDecision.SHOW, cache.get("com.app", "channel"))
    }
}

class ShouldPeekCancelCachedHideTest {

    @Test
    fun `only cached HIDE on a hideable non-call notification peeks cancel`() {
        assertTrue(
            shouldPeekCancelCachedHide(
                cached = CachedHideDecision.HIDE,
                isCallOrAlarm = false,
                isUnhideable = false,
            ),
        )
        assertFalse(
            shouldPeekCancelCachedHide(
                cached = CachedHideDecision.SHOW,
                isCallOrAlarm = false,
                isUnhideable = false,
            ),
        )
        assertFalse(
            shouldPeekCancelCachedHide(
                cached = null,
                isCallOrAlarm = false,
                isUnhideable = false,
            ),
        )
        assertFalse(
            shouldPeekCancelCachedHide(
                cached = CachedHideDecision.HIDE,
                isCallOrAlarm = true,
                isUnhideable = false,
            ),
        )
        assertFalse(
            shouldPeekCancelCachedHide(
                cached = CachedHideDecision.HIDE,
                isCallOrAlarm = false,
                isUnhideable = true,
            ),
        )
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
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.resetHushboxSettingsStorage()
        quietMode = QuietModeStateStore(context, testApplicationScope(), HideDecisionCacheInvalidator.forTests(cache))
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
    fun `quiet mode active is early hide`() {
        quietMode.enableManual()
        val outcome = fastPath.resolve("com.chat", "msgs", gate())
        assertTrue(outcome is NotificationHideFastPath.Outcome.Hide)
        assertEquals(CachedHideDecision.HIDE, cache.get("com.chat", "msgs"))
    }

    @Test
    fun `whitelist IMPORTANT is early show`() {
        val outcome = fastPath.resolve(
            "com.chat",
            "msgs",
            gate(rawRulePriority = Priority.IMPORTANT),
        )
        assertTrue(outcome is NotificationHideFastPath.Outcome.Show)
        assertEquals(CachedHideDecision.SHOW, cache.get("com.chat", "msgs"))
    }

    @Test
    fun `quiet plus respectWhitelist whitelist falls through to show not early quiet hide`() {
        // Порядок в resolve: quiet проверяется до whitelist, но isQuietModeMuted
        // возвращает false при whitelisted && respectWhitelist — quiet-ветка не срабатывает,
        // дальше whitelist даёт Show.
        quietMode.enableManual()
        assertTrue(quietMode.respectWhitelist.value)
        val outcome = fastPath.resolve(
            "com.chat",
            "msgs",
            gate(rawRulePriority = Priority.IMPORTANT),
        )
        assertTrue(outcome is NotificationHideFastPath.Outcome.Show)
    }

    @Test
    fun `call or alarm category is early show`() {
        val outcome = fastPath.resolve(
            "com.voip",
            "calls",
            gate(isCallOrAlarm = true),
        )
        assertTrue(outcome is NotificationHideFastPath.Outcome.Show)
        assertEquals(CachedHideDecision.SHOW, cache.get("com.voip", "calls"))
    }

    @Test
    fun `cached hide is returned on second resolve`() {
        cache.put("com.chat", "msgs", CachedHideDecision.HIDE)
        val outcome = fastPath.resolve("com.chat", "msgs", gate())
        assertTrue(outcome is NotificationHideFastPath.Outcome.Hide)
    }

    @Test
    fun `rememberDecision stores cancel on package and template keys`() {
        fastPath.rememberDecision(
            "com.chat",
            "msgs",
            templateId = "t1",
            shadeAction = ShadeAction.CANCEL,
            channelDismissals = 0.0,
            templateDismissals = 0.0,
        )
        assertEquals(CachedHideDecision.HIDE, cache.get("com.chat", "msgs"))
        assertEquals(CachedHideDecision.HIDE, cache.get("com.chat", "msgs", "t1"))
    }

    @Test
    fun `rememberDecision does not cache a low score that stays in the shade`() {
        fastPath.rememberDecision(
            "com.chat",
            "msgs",
            templateId = "t1",
            shadeAction = ShadeAction.LEAVE,
            channelDismissals = 0.0,
            templateDismissals = 0.0,
        )
        assertNull(cache.get("com.chat", "msgs"))
        assertNull(cache.get("com.chat", "msgs", "t1"))
    }

    @Test
    fun `template snooze is not cached on the bare channel`() {
        fastPath.rememberDecision(
            "ru.setka",
            "fcm_fallback_notification_channel",
            templateId = "tpl-promo",
            shadeAction = ShadeAction.SNOOZE,
            channelDismissals = 0.0,
            templateDismissals = 3.0,
        )
        assertNull(cache.get("ru.setka", "fcm_fallback_notification_channel"))
        assertEquals(
            CachedHideDecision.SNOOZE,
            cache.get("ru.setka", "fcm_fallback_notification_channel", "tpl-promo"),
        )
        assertTrue(
            fastPath.resolve(
                "ru.setka",
                "fcm_fallback_notification_channel",
                gate(),
                templateId = "tpl-promo",
            ) is NotificationHideFastPath.Outcome.Hide,
        )
        assertTrue(
            fastPath.resolve(
                "ru.setka",
                "fcm_fallback_notification_channel",
                gate(),
                templateId = "tpl-other",
            ) is NotificationHideFastPath.Outcome.Unknown,
        )
    }

    @Test
    fun `channel snooze still covers the bare channel`() {
        fastPath.rememberDecision(
            "ru.setka",
            "Mindbox",
            templateId = "tpl-promo",
            shadeAction = ShadeAction.SNOOZE,
            channelDismissals = 1.0,
            templateDismissals = 3.0,
        )
        assertEquals(CachedHideDecision.SNOOZE, cache.get("ru.setka", "Mindbox"))
    }

    @Test
    fun `channel SHOW does not skip a template that is not cached`() {
        cache.put("ru.setka", "Mindbox", CachedHideDecision.SHOW)
        assertTrue(
            fastPath.resolve("ru.setka", "Mindbox", gate(), templateId = "tpl-promo")
                is NotificationHideFastPath.Outcome.Unknown,
        )
        assertTrue(fastPath.resolve("ru.setka", "Mindbox", gate()) is NotificationHideFastPath.Outcome.Show)
    }

    @Test
    fun `rememberDecision does not cache HIDE for SMS packages`() {
        fastPath.rememberDecision(
            "com.google.android.apps.messaging",
            "bugle_default_channel",
            templateId = "tpl",
            isSmsPackage = true,
            shadeAction = ShadeAction.CANCEL,
            channelDismissals = 0.0,
            templateDismissals = 0.0,
        )
        assertNull(cache.get("com.google.android.apps.messaging", "bugle_default_channel"))
        assertNull(cache.get("com.google.android.apps.messaging", "bugle_default_channel", "tpl"))
    }

    @Test
    fun `peekCachedHide returns false for SMS even when channel is cached HIDE`() {
        cache.put("com.google.android.apps.messaging", "bugle_default_channel", CachedHideDecision.HIDE)
        assertFalse(
            fastPath.peekCachedHide(
                "com.google.android.apps.messaging",
                "bugle_default_channel",
                isCallOrAlarm = false,
                isSmsPackage = true,
            ),
        )
        assertTrue(
            fastPath.peekCachedHide(
                "com.google.android.apps.messaging",
                "bugle_default_channel",
                isCallOrAlarm = false,
                isSmsPackage = false,
            ),
        )
    }

    @Test
    fun `peekCachedHide uses all-channels HIDE when concrete channel missing`() {
        cache.put("com.game", AppRuleEntity.ALL_CHANNELS_ID, CachedHideDecision.HIDE)
        assertTrue(fastPath.peekCachedHide("com.game", "events", isCallOrAlarm = false))
    }

    @Test
    fun `peekCachedHide is true only for cached HIDE without call-alarm or unhideable`() {
        cache.put("com.spam", "promo", CachedHideDecision.HIDE)
        assertTrue(fastPath.peekCachedHide("com.spam", "promo", isCallOrAlarm = false))
        assertFalse(fastPath.peekCachedHide("com.spam", "promo", isCallOrAlarm = true))
        assertFalse(
            fastPath.peekCachedHide("com.spam", "promo", isCallOrAlarm = false, isUnhideable = true),
        )
    }

    @Test
    fun `peekCachedHide ignores SHOW and empty cache`() {
        assertFalse(fastPath.peekCachedHide("com.chat", "msgs", isCallOrAlarm = false))
        cache.put("com.chat", "msgs", CachedHideDecision.SHOW)
        assertFalse(fastPath.peekCachedHide("com.chat", "msgs", isCallOrAlarm = false))
    }

    @Test
    fun `peekCachedHide does not hide a call even when the channel is cached HIDE`() {
        cache.put("com.voip", "calls", CachedHideDecision.HIDE)
        assertFalse(fastPath.peekCachedHide("com.voip", "calls", isCallOrAlarm = true))
    }

    @Test
    fun `unconditional blacklist hides without extras and is cacheable`() {
        val outcome = fastPath.resolveWithoutContent(
            "com.spam",
            "promo",
            hints(blacklist = true),
        )
        assertTrue(outcome is NotificationHideFastPath.Outcome.Hide)
        assertEquals(CachedHideDecision.HIDE, cache.get("com.spam", "promo"))
    }

    @Test
    fun `emergency beats unconditional blacklist without extras`() {
        val outcome = fastPath.resolveWithoutContent(
            "com.wea",
            "alert",
            hints(emergency = true, blacklist = true),
        )
        assertTrue(outcome is NotificationHideFastPath.Outcome.Show)
        assertEquals(CachedHideDecision.SHOW, cache.get("com.wea", "alert"))
    }

    @Test
    fun `quiet mode hides without extras when whitelist is not needed`() {
        quietMode.enableManual()
        val outcome = fastPath.resolveWithoutContent("com.chat", "msgs", hints())
        assertTrue(outcome is NotificationHideFastPath.Outcome.Hide)
        assertEquals(CachedHideDecision.HIDE, cache.get("com.chat", "msgs"))
    }

    @Test
    fun `quiet plus unconditional whitelist with respectWhitelist does not hide without extras`() {
        quietMode.enableManual()
        assertTrue(quietMode.respectWhitelist.value)
        val outcome = fastPath.resolveWithoutContent(
            "com.chat",
            "msgs",
            hints(whitelist = true),
        )
        assertTrue(outcome is NotificationHideFastPath.Outcome.Unknown)
        assertNull(cache.get("com.chat", "msgs"))
    }

    @Test
    fun `quiet plus text-pattern whitelist candidate waits for extras`() {
        quietMode.enableManual()
        val outcome = fastPath.resolveWithoutContent(
            "com.chat",
            "msgs",
            hints(textWhitelist = true),
        )
        assertTrue(outcome is NotificationHideFastPath.Outcome.Unknown)
    }

    @Test
    fun `quiet hides whitelisted package when respectWhitelist is off`() {
        quietMode.enableManual()
        quietMode.setRespectWhitelist(false)
        val outcome = fastPath.resolveWithoutContent(
            "com.chat",
            "msgs",
            hints(whitelist = true),
        )
        assertTrue(outcome is NotificationHideFastPath.Outcome.Hide)
    }

    @Test
    fun `critical and call stay Unknown without extras so text-pattern blacklist can still hide`() {
        assertTrue(
            fastPath.resolveWithoutContent("com.bank", "otp", hints(critical = true))
                is NotificationHideFastPath.Outcome.Unknown,
        )
        assertTrue(
            fastPath.resolveWithoutContent("com.voip", "calls", hints(call = true))
                is NotificationHideFastPath.Outcome.Unknown,
        )
    }

    @Test
    fun `critical with unconditional blacklist hides without extras`() {
        val outcome = fastPath.resolveWithoutContent(
            "com.bank",
            "otp",
            hints(critical = true, blacklist = true),
        )
        assertTrue(outcome is NotificationHideFastPath.Outcome.Hide)
    }

    @Test
    fun `quiet mode peek hides a plain package and writes HIDE`() {
        quietMode.enableManual()
        assertTrue(
            fastPath.peekQuietModeHide(
                "com.chat",
                "msgs",
                isCallOrAlarm = false,
                isUnhideable = false,
                isSmsPackage = false,
                facts = QuietModePeekFacts(appType = null, hasUnconditionalWhitelist = false, hasTextPatternWhitelistCandidate = false),
            ),
        )
        assertEquals(CachedHideDecision.HIDE, cache.get("com.chat", "msgs"))
    }

    @Test
    fun `quiet mode peek does not hide sms critical call whitelist or a cold quiet mode`() {
        val plain = QuietModePeekFacts(null, hasUnconditionalWhitelist = false, hasTextPatternWhitelistCandidate = false)
        assertFalse(
            fastPath.peekQuietModeHide("com.chat", "msgs", isCallOrAlarm = false, isUnhideable = false, isSmsPackage = false, facts = plain),
        )
        quietMode.enableManual()
        assertFalse(
            fastPath.peekQuietModeHide("com.sms", "sms", isCallOrAlarm = false, isUnhideable = false, isSmsPackage = true, facts = plain),
        )
        assertFalse(
            fastPath.peekQuietModeHide(
                "com.bank",
                "otp",
                isCallOrAlarm = false,
                isUnhideable = false,
                isSmsPackage = false,
                facts = plain.copy(appType = CriticalAppType.BANKING),
            ),
        )
        assertFalse(
            fastPath.peekQuietModeHide("com.voip", "calls", isCallOrAlarm = true, isUnhideable = false, isSmsPackage = false, facts = plain),
        )
        assertFalse(
            fastPath.peekQuietModeHide(
                "com.chat",
                "msgs",
                isCallOrAlarm = false,
                isUnhideable = false,
                isSmsPackage = false,
                facts = plain.copy(hasUnconditionalWhitelist = true),
            ),
        )
        assertFalse(
            fastPath.peekQuietModeHide(
                "com.chat",
                "msgs",
                isCallOrAlarm = false,
                isUnhideable = false,
                isSmsPackage = false,
                facts = plain.copy(hasTextPatternWhitelistCandidate = true),
            ),
        )
        assertNull(cache.get("com.chat", "msgs"))
        assertTrue(
            fastPath.peekQuietModeHide(
                "com.android.deskclock",
                "status",
                isCallOrAlarm = false,
                isUnhideable = false,
                isSmsPackage = false,
                facts = plain.copy(appType = CriticalAppType.CLOCK),
            ),
        )
    }

    private fun hints(
        emergency: Boolean = false,
        critical: Boolean = false,
        call: Boolean = false,
        blacklist: Boolean = false,
        whitelist: Boolean = false,
        textWhitelist: Boolean = false,
    ) = ContentFreeHideHints(
        isEmergencyPackage = emergency,
        isCriticalPackage = critical,
        isCallOrAlarmCategory = call,
        hasUnconditionalBlacklist = blacklist,
        hasUnconditionalWhitelist = whitelist,
        hasTextPatternWhitelistCandidate = textWhitelist,
    )
}

/** Юнит-тесты [isQuietModeMuted] — общая логика early-exit и decide. */
@RunWith(RobolectricTestRunner::class)
class QuietModeMuteHelperTest {

    private lateinit var quietMode: QuietModeStateStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.resetHushboxSettingsStorage()
        quietMode = context.quietModeStateStore()
    }

    @Test
    fun `critical emergency and call-alarm are never muted even when quiet is active`() {
        quietMode.enableManual()
        assertFalse(
            isQuietModeMuted(
                quietModeStateStore = quietMode,
                isWhitelisted = false,
                isCriticalPackage = true,
                isEmergencyPackage = false,
                isCallOrAlarmCategory = false,
            ),
        )
        assertFalse(
            isQuietModeMuted(
                quietModeStateStore = quietMode,
                isWhitelisted = false,
                isCriticalPackage = false,
                isEmergencyPackage = true,
                isCallOrAlarmCategory = false,
            ),
        )
        assertFalse(
            isQuietModeMuted(
                quietModeStateStore = quietMode,
                isWhitelisted = false,
                isCriticalPackage = false,
                isEmergencyPackage = false,
                isCallOrAlarmCategory = true,
            ),
        )
    }

    @Test
    fun `whitelist with respectWhitelist is not muted`() {
        quietMode.enableManual()
        assertTrue(quietMode.respectWhitelist.value)
        assertFalse(
            isQuietModeMuted(
                quietModeStateStore = quietMode,
                isWhitelisted = true,
                isCriticalPackage = false,
                isEmergencyPackage = false,
                isCallOrAlarmCategory = false,
            ),
        )
    }

    @Test
    fun `whitelist with respectWhitelist false is muted when quiet is active`() {
        quietMode.enableManual()
        quietMode.setRespectWhitelist(false)
        assertTrue(
            isQuietModeMuted(
                quietModeStateStore = quietMode,
                isWhitelisted = true,
                isCriticalPackage = false,
                isEmergencyPackage = false,
                isCallOrAlarmCategory = false,
            ),
        )
    }

    @Test
    fun `quiet active with no exemptions is muted`() {
        quietMode.enableManual()
        assertTrue(
            isQuietModeMuted(
                quietModeStateStore = quietMode,
                isWhitelisted = false,
                isCriticalPackage = false,
                isEmergencyPackage = false,
                isCallOrAlarmCategory = false,
            ),
        )
    }
}
