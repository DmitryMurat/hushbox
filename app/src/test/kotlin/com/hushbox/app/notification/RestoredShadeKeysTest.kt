package com.hushbox.app.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoredShadeKeysTest {

    @Test
    fun `same text stays protected and a different text drops the key`() {
        val keys = RestoredShadeKeys()
        keys.remember("chat", "Mail", "Hello")

        assertTrue(keys.keeps("chat", listOf("Mail" to "Hello")))
        assertTrue(keys.contains("chat"))

        assertFalse(keys.keeps("chat", listOf("Mail" to "Next message")))
        assertFalse(keys.contains("chat"))
    }

    @Test
    fun `alternate candidate matches the stored text`() {
        val keys = RestoredShadeKeys()
        keys.remember("chat", "Mail", "Hello")

        assertTrue(
            keys.keeps(
                "chat",
                listOf(null to null, "Mail" to "Hello"),
            ),
        )
    }

    @Test
    fun `rememberIfAbsent does not overwrite an explicit restore`() {
        val keys = RestoredShadeKeys()
        keys.remember("chat", "Mail", "Hello")
        keys.rememberIfAbsent("chat", "Mail", "Older")

        assertTrue(keys.keeps("chat", listOf("Mail" to "Hello")))
    }

    @Test
    fun `forget drops the key before a later post`() {
        val keys = RestoredShadeKeys()
        keys.remember("chat", "Mail", "Hello")
        keys.forget("chat")

        assertFalse(keys.keeps("chat", listOf("Mail" to "Hello")))
    }

    @Test
    fun `cached channel snooze is skipped only for a restored key`() {
        assertTrue(shouldSkipCachedRatingSnooze(restoredKey = true, cachedSnooze = true))
        assertFalse(shouldSkipCachedRatingSnooze(restoredKey = false, cachedSnooze = true))
        assertFalse(shouldSkipCachedRatingSnooze(restoredKey = true, cachedSnooze = false))
    }

    @Test
    fun `leaving the shade clears a rating snooze and leaves cancel alone`() {
        val snoozed = decision(ShadeAction.SNOOZE).leavingRestoredShade()
        assertEquals(ShadeAction.LEAVE, snoozed.shadeAction)
        assertFalse(snoozed.shouldHide)
        assertFalse(snoozed.ratingSnoozed)
        assertEquals(Priority.IMPORTANT, snoozed.priority)
        assertTrue(snoozed.replacesHiddenRow)

        val alreadyLeft = decision(ShadeAction.LEAVE).leavingRestoredShade()
        assertEquals(ShadeAction.LEAVE, alreadyLeft.shadeAction)
        assertTrue(alreadyLeft.replacesHiddenRow)

        val cancelled = decision(ShadeAction.CANCEL).leavingRestoredShade()
        assertEquals(ShadeAction.CANCEL, cancelled.shadeAction)
        assertTrue(cancelled.shouldHide)
        assertFalse(cancelled.replacesHiddenRow)
    }

    private fun decision(action: ShadeAction) = NotificationIngestionUseCase.Decision(
        notificationKey = "k",
        packageName = "p",
        postedAt = 0L,
        title = "t",
        text = "x",
        isSystemNotification = false,
        isWhitelisted = false,
        isBlacklisted = false,
        attachmentPath = null,
        ruleId = null,
        features = null,
        score = 0.1,
        priority = Priority.LOW,
        quietModeMuted = false,
        shouldHide = action != ShadeAction.LEAVE,
        shadeAction = action,
        ratingSnoozed = action == ShadeAction.SNOOZE,
    )
}
