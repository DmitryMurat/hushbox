package com.hushbox.app.notification

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.RuleEventCountRow
import com.hushbox.app.data.local.RuleKind
import org.junit.Assert.assertEquals
import org.junit.Test

class RuleEffectivenessStatsTest {

    private fun rule(id: Long, kind: RuleKind, packageName: String = "com.example.app") = AppRuleEntity(
        id = id,
        kind = kind,
        packageName = packageName,
        channelId = AppRuleEntity.ALL_CHANNELS_ID,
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
    fun `rules are sorted by estimated time saved, then trigger count, descending`() {
        val counts = listOf(
            RuleEventCountRow(ruleId = 1, eventType = NotificationEventType.POSTED, count = 2),
            RuleEventCountRow(ruleId = 2, eventType = NotificationEventType.POSTED, count = 10),
            RuleEventCountRow(ruleId = 3, eventType = NotificationEventType.POSTED, count = 20),
        )
        val rules = listOf(
            rule(1, RuleKind.BLACKLIST),
            rule(2, RuleKind.BLACKLIST),
            rule(3, RuleKind.WHITELIST),
            rule(4, RuleKind.WHITELIST),
        )

        val result = aggregateRuleEffectiveness(rules, counts)

        assertEquals(listOf(2L, 1L, 3L, 4L), result.map { it.rule.id })
    }
}
