package com.hushbox.app.data.repository

import org.junit.Assert.assertFalse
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
}
