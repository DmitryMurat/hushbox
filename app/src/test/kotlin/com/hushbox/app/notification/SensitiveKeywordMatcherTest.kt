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

    @Test
    fun `matches OTP and auth phrases used in SMS`() {
        assertTrue(SensitiveKeywordMatcher.matches(null, "Никому не сообщайте код 1234"))
        assertTrue(SensitiveKeywordMatcher.matches(null, "Никому не говорите код 9773! Вы платите"))
        assertTrue(SensitiveKeywordMatcher.matches(null, "Сохраните ваши одноразовые пароли"))
        assertTrue(SensitiveKeywordMatcher.matches(null, "Обратите внимание! Для Вашей учетной записи было проведено изменение пароля."))
        assertTrue(
            SensitiveKeywordMatcher.matches(
                null,
                "На вашу учётную запись зарегистрировано устройство Find N5.",
            ),
        )
    }

    @Test
    fun `does not treat promo code wording as OTP`() {
        assertFalse(SensitiveKeywordMatcher.matches(null, "Для Вас скидка 7% по промокоду PRTCN87ACA"))
        assertFalse(SensitiveKeywordMatcher.matches(null, "подвеска по коду s95w до 04.09"))
        assertFalse(
            SensitiveKeywordMatcher.matches(
                "SUNLIGHT",
                "Вам подарок ко Дню Рождения! Скидки до 80%",
            ),
        )
    }
}
