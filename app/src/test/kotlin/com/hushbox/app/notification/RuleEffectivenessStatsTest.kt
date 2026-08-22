package com.hushbox.app.notification

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.RuleEventCountRow
import com.hushbox.app.data.local.RuleKind
import org.junit.Assert.assertEquals
import org.junit.Test

class RuleEffectivenessStatsTest {

    private fun rule(id: Long, kind: RuleKind, packageName: String = "com.example.app", channelId: String = AppRuleEntity.ALL_CHANNELS_ID) =
        AppRuleEntity(
            id = id,
            kind = kind,
            packageName = packageName,
            channelId = channelId,
            enabled = true,
            createdAt = 0,
        )

    @Test
    fun `a rule with no events gets zero trigger count and time saved`() {
        val result = aggregateRuleEffectiveness(listOf(rule(1, RuleKind.BLACKLIST)), emptyList())

        assertEquals(1, result.size)
        assertEquals(0, result[0].triggerCount)
        assertEquals(0L, result[0].estimatedTimeSavedMs)
    }

    @Test
    fun `a blacklist rule accumulates time saved per posted event`() {
        val counts = listOf(RuleEventCountRow(ruleId = 1, eventType = NotificationEventType.POSTED, count = 4))

        val result = aggregateRuleEffectiveness(listOf(rule(1, RuleKind.BLACKLIST)), counts)

        assertEquals(4, result[0].triggerCount)
        assertEquals(4 * TIME_SAVED_PER_HIDDEN_NOTIFICATION_MS, result[0].estimatedTimeSavedMs)
    }

    @Test
    fun `a whitelist rule counts triggers but saves no time`() {
        val counts = listOf(RuleEventCountRow(ruleId = 1, eventType = NotificationEventType.POSTED, count = 7))

        val result = aggregateRuleEffectiveness(listOf(rule(1, RuleKind.WHITELIST)), counts)

        assertEquals(7, result[0].triggerCount)
        assertEquals(0L, result[0].estimatedTimeSavedMs)
    }

    @Test
    fun `non-POSTED event types are ignored`() {
        val counts = listOf(
            RuleEventCountRow(ruleId = 1, eventType = NotificationEventType.POSTED, count = 2),
            RuleEventCountRow(ruleId = 1, eventType = NotificationEventType.OPENED, count = 99),
        )

        val result = aggregateRuleEffectiveness(listOf(rule(1, RuleKind.BLACKLIST)), counts)

        assertEquals(2, result[0].triggerCount)
    }

    @Test
    fun `multiple rules of the same app and kind are merged into a single row`() {
        val counts = listOf(
            RuleEventCountRow(ruleId = 1, eventType = NotificationEventType.POSTED, count = 2),
            RuleEventCountRow(ruleId = 2, eventType = NotificationEventType.POSTED, count = 3),
        )
        val rules = listOf(
            rule(1, RuleKind.BLACKLIST, packageName = "com.example.spam", channelId = "promo"),
            rule(2, RuleKind.BLACKLIST, packageName = "com.example.spam", channelId = "newsletter"),
        )

        val result = aggregateRuleEffectiveness(rules, counts)

        assertEquals(1, result.size)
        assertEquals("com.example.spam", result[0].packageName)
        assertEquals(5, result[0].triggerCount)
        assertEquals(5 * TIME_SAVED_PER_HIDDEN_NOTIFICATION_MS, result[0].estimatedTimeSavedMs)
    }

    @Test
    fun `whitelist and blacklist rules of the same app stay in separate rows`() {
        val counts = listOf(
            RuleEventCountRow(ruleId = 1, eventType = NotificationEventType.POSTED, count = 2),
            RuleEventCountRow(ruleId = 2, eventType = NotificationEventType.POSTED, count = 3),
        )
        val rules = listOf(
            rule(1, RuleKind.WHITELIST, packageName = "com.example.app"),
            rule(2, RuleKind.BLACKLIST, packageName = "com.example.app"),
        )

        val result = aggregateRuleEffectiveness(rules, counts)

        assertEquals(2, result.size)
        val whitelistRow = result.single { it.kind == RuleKind.WHITELIST }
        val blacklistRow = result.single { it.kind == RuleKind.BLACKLIST }
        assertEquals(2, whitelistRow.triggerCount)
        assertEquals(0L, whitelistRow.estimatedTimeSavedMs)
        assertEquals(3, blacklistRow.triggerCount)
        assertEquals(3 * TIME_SAVED_PER_HIDDEN_NOTIFICATION_MS, blacklistRow.estimatedTimeSavedMs)
    }

    @Test
    fun `rules are sorted by trigger count descending, then by package name ascending`() {
        val counts = listOf(
            RuleEventCountRow(ruleId = 1, eventType = NotificationEventType.POSTED, count = 2),
            RuleEventCountRow(ruleId = 2, eventType = NotificationEventType.POSTED, count = 10),
            RuleEventCountRow(ruleId = 3, eventType = NotificationEventType.POSTED, count = 10),
        )
        val rules = listOf(
            rule(1, RuleKind.BLACKLIST, packageName = "com.example.low"),
            rule(2, RuleKind.BLACKLIST, packageName = "com.example.zzz"),
            rule(3, RuleKind.BLACKLIST, packageName = "com.example.aaa"),
            rule(4, RuleKind.WHITELIST, packageName = "com.example.never"),
        )

        val result = aggregateRuleEffectiveness(rules, counts)

        assertEquals(
            listOf("com.example.aaa", "com.example.zzz", "com.example.low", "com.example.never"),
            result.map { it.packageName },
        )
    }
}
