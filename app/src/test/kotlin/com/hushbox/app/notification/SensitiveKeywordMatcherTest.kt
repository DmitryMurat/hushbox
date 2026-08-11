package com.hushbox.app.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveKeywordMatcherTest {

    @Test
    fun `matches English OTP and confirmation code phrasing`() {
        assertTrue(SensitiveKeywordMatcher.matches("Your OTP", "123456 is your one-time code"))
        assertTrue(SensitiveKeywordMatcher.matches("Verification code", "Use 482910 to verify"))
        assertTrue(SensitiveKeywordMatcher.matches(null, "Your confirmation code is 5521"))
    }

    @Test
    fun `matches Russian confirmation code phrasing`() {
        assertTrue(SensitiveKeywordMatcher.matches("Код подтверждения", "482910"))
        assertTrue(SensitiveKeywordMatcher.matches(null, "Ваш одноразовый код: 1234"))
    }

    @Test
    fun `matches order and tracking number phrasing in both languages`() {
        assertTrue(SensitiveKeywordMatcher.matches("Order #12345 shipped", null))
        assertTrue(SensitiveKeywordMatcher.matches(null, "Номер заказа 88213 передан в доставку"))
        assertTrue(SensitiveKeywordMatcher.matches(null, "Ваш трек-номер: RA123456789RU"))
    }

    @Test
    fun `does not match unrelated notification text`() {
        assertFalse(SensitiveKeywordMatcher.matches("New message", "Hey, are you free tonight?"))
        assertFalse(SensitiveKeywordMatcher.matches(null, null))
        assertFalse(SensitiveKeywordMatcher.matches("", ""))
    }

    @Test
    fun `does not match order phrasing without an actual number`() {
        assertFalse(SensitiveKeywordMatcher.matches("Заказ принят", "Ваш заказ уже готовится"))
        assertFalse(SensitiveKeywordMatcher.matches(null, "Проверьте номер заказа в приложении"))
        assertFalse(SensitiveKeywordMatcher.matches("Order shipped", "Check your order number in the app"))
    }

    @Test
    fun `matches order phrasing without a colon separator`() {
        assertTrue(SensitiveKeywordMatcher.matches(null, "Ваш трек-номер RA123456789RU"))
        assertTrue(SensitiveKeywordMatcher.matches("Order number 12345 shipped", null))
    }
}
