package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.notification.Priority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Пара к [AppWhitelistRuleRepositoryImplTest] для in-memory версии того же алгоритма (см.
 * [findEnabledRulePriorityInMemory]) — без Room, чистая функция, поэтому без Robolectric.
 */
class FindEnabledRulePriorityInMemoryTest {

    private fun rule(
        channelId: String,
        priority: Priority = Priority.IMPORTANT,
        textPattern: String? = null,
        packageName: String = "com.example.app",
    ) = AppRuleEntity(
        kind = RuleKind.WHITELIST,
        packageName = packageName,
        channelId = channelId,
        priority = priority,
        enabled = true,
        createdAt = 1_000,
        textPattern = textPattern,
    )

    @Test
    fun `is null when no rule matches`() {
        assertNull(findEnabledRulePriorityInMemory(emptyList(), "com.example.app", "messages", null, null))
    }

    @Test
    fun `returns the priority for an exact channel match`() {
        val rules = listOf(rule(channelId = "messages", priority = Priority.LOW))

        assertEquals(Priority.LOW, findEnabledRulePriorityInMemory(rules, "com.example.app", "messages", null, null))
        assertNull(findEnabledRulePriorityInMemory(rules, "com.example.app", "promo", null, null))
    }

    @Test
    fun `falls back to a null channelId as ALL_CHANNELS_ID`() {
        val rules = listOf(rule(channelId = AppRuleEntity.ALL_CHANNELS_ID))

        assertEquals(Priority.IMPORTANT, findEnabledRulePriorityInMemory(rules, "com.example.app", null, null, null))
    }

    @Test
    fun `a rule with a textPattern only applies when title or text contains it`() {
        val rules = listOf(rule(channelId = "messages", textPattern = "КОД"))

        assertNull(findEnabledRulePriorityInMemory(rules, "com.example.app", "messages", "Заказ", "Собираем"))
        assertEquals(
            Priority.IMPORTANT,
            findEnabledRulePriorityInMemory(rules, "com.example.app", "messages", "Ваш код подтверждения", null),
        )
    }

    @Test
    fun `a rule with a textPattern takes priority over a catch-all rule on the same app plus channel`() {
        val rules = listOf(
            rule(channelId = "messages", priority = Priority.LOW),
            rule(channelId = "messages", priority = Priority.IMPORTANT, textPattern = "код"),
        )

        assertEquals(Priority.IMPORTANT, findEnabledRulePriorityInMemory(rules, "com.example.app", "messages", "Ваш код", null))
        assertEquals(Priority.LOW, findEnabledRulePriorityInMemory(rules, "com.example.app", "messages", "Другое", null))
    }

    @Test
    fun `an exact channel rule takes priority over an ALL_CHANNELS rule for the same app`() {
        val rules = listOf(
            rule(channelId = AppRuleEntity.ALL_CHANNELS_ID, priority = Priority.LOW),
            rule(channelId = "messages", priority = Priority.IMPORTANT),
        )

        assertEquals(Priority.IMPORTANT, findEnabledRulePriorityInMemory(rules, "com.example.app", "messages", null, null))
        assertEquals(Priority.LOW, findEnabledRulePriorityInMemory(rules, "com.example.app", "promo", null, null))
    }

    @Test
    fun `rules for other packages never match`() {
        val rules = listOf(rule(channelId = AppRuleEntity.ALL_CHANNELS_ID, packageName = "com.example.other"))

        assertNull(findEnabledRulePriorityInMemory(rules, "com.example.app", "messages", null, null))
    }

    @Test
    fun `a null packageName is always null regardless of matching rules`() {
        val rules = listOf(rule(channelId = AppRuleEntity.ALL_CHANNELS_ID))

        assertNull(findEnabledRulePriorityInMemory(rules, null, "messages", null, null))
    }
}
