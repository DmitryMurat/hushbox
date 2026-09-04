package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleTextMatcherTest {

    @Test
    fun `null or blank pattern always matches`() {
        assertTrue(matchesTextPattern(null, title = null, text = null))
        assertTrue(matchesTextPattern("", title = "Title", text = "Text"))
        assertTrue(matchesTextPattern("   ", title = null, text = null))
    }

    @Test
    fun `matches case-insensitively against the title`() {
        assertTrue(matchesTextPattern("код", title = "Ваш КОД подтверждения", text = null))
    }

    @Test
    fun `matches case-insensitively against the text`() {
        assertTrue(matchesTextPattern("order", title = null, text = "Your Order has shipped"))
    }

    @Test
    fun `does not match when the pattern is absent from both fields`() {
        assertFalse(matchesTextPattern("код", title = "Заказ принят", text = "Мы собираем ваш заказ"))
    }

    @Test
    fun `negated blank pattern still always matches`() {
        assertTrue(matchesTextPattern(null, title = null, text = null, negated = true))
        assertTrue(matchesTextPattern("", title = "Title", text = "Text", negated = true))
    }

    @Test
    fun `negated pattern matches when the substring is absent`() {
        assertTrue(matchesTextPattern("код", title = "Заказ принят", text = "Мы собираем ваш заказ", negated = true))
    }

    @Test
    fun `negated pattern does not match when the substring is present`() {
        assertFalse(matchesTextPattern("код", title = "Ваш КОД подтверждения", text = null, negated = true))
    }

    @Test
    fun `unconditional matcher ignores text-pattern and negated rules`() {
        val rules = listOf(
            rule(textPattern = "промо"),
            rule(textPattern = "код", isNegated = true),
            rule(textPattern = null, channelId = "promo"),
        )

        val matched = findUnconditionalMatchingRuleInMemory(rules, "com.spam", "promo")
        assertNotNull(matched)
        assertNull(matched?.textPattern)
        assertEquals("promo", matched?.channelId)
    }

    @Test
    fun `unconditional matcher prefers exact channel over all-channels`() {
        val rules = listOf(
            rule(channelId = AppRuleEntity.ALL_CHANNELS_ID),
            rule(channelId = "promo"),
        )
        val matched = findUnconditionalMatchingRuleInMemory(rules, "com.spam", "promo")
        assertEquals("promo", matched?.channelId)
    }

    @Test
    fun `unconditional matcher skips disabled rules and other packages`() {
        val rules = listOf(
            rule(enabled = false),
            rule(packageName = "com.other"),
        )
        assertNull(findUnconditionalMatchingRuleInMemory(rules, "com.spam", "promo"))
    }

    @Test
    fun `text-pattern candidate is true only for enabled non-blank pattern on this package`() {
        assertFalse(
            hasTextPatternRuleCandidateInMemory(
                listOf(rule(textPattern = "промо", enabled = false)),
                "com.spam",
                "promo",
            ),
        )
        assertTrue(
            hasTextPatternRuleCandidateInMemory(
                listOf(rule(textPattern = "промо", channelId = AppRuleEntity.ALL_CHANNELS_ID)),
                "com.spam",
                "promo",
            ),
        )
        assertFalse(
            hasTextPatternRuleCandidateInMemory(
                listOf(rule(textPattern = null)),
                "com.spam",
                "promo",
            ),
        )
    }

    private fun rule(
        packageName: String = "com.spam",
        channelId: String = AppRuleEntity.ALL_CHANNELS_ID,
        textPattern: String? = null,
        enabled: Boolean = true,
        isNegated: Boolean = false,
    ) = AppRuleEntity(
        kind = RuleKind.BLACKLIST,
        packageName = packageName,
        channelId = channelId,
        enabled = enabled,
        createdAt = 1L,
        textPattern = textPattern,
        isNegated = isNegated,
    )
}
