package com.hushbox.app.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationTemplateFingerprintTest {

    @Test
    fun `order notifications with different numbers share a template`() {
        val first = NotificationTemplateFingerprint.from("Заказ №1847291 оплачен", null)
        val second = NotificationTemplateFingerprint.from("Заказ №9901 оплачен", null)
        assertEquals(first.templateId, second.templateId)
        assertEquals("заказ №# оплачен", first.preview)
        assertEquals("заказ №# оплачен", second.preview)
    }

    @Test
    fun `nps and purchase copy from the same channel get different templates`() {
        val purchase = NotificationTemplateFingerprint.from("Заказ №1847291 оплачен", null)
        val nps = NotificationTemplateFingerprint.from("Вам понравился заказ?", null)
        assertNotEquals(purchase.templateId, nps.templateId)
    }

    @Test
    fun `unique chat-like texts get different templates`() {
        val one = NotificationTemplateFingerprint.from("Иван", "Привет, как дела вечером?")
        val two = NotificationTemplateFingerprint.from("Мария", "Ок, давай в семь")
        assertNotEquals(one.templateId, two.templateId)
    }

    @Test
    fun `emails and uuids are stripped like digits`() {
        val withIds = NotificationTemplateFingerprint.from(
            "Квитанция",
            "Чек 3fa85f64-5717-4562-b3fc-2c963f66afa6 отправлен на user@example.com",
        )
        val otherIds = NotificationTemplateFingerprint.from(
            "Квитанция",
            "Чек 00000000-0000-0000-0000-000000000000 отправлен на other@shop.ru",
        )
        assertEquals(withIds.templateId, otherIds.templateId)
        assertEquals("квитанция чек # отправлен на #", withIds.preview)
    }

    @Test
    fun `matching is case-insensitive and ignores extra whitespace`() {
        val compact = NotificationTemplateFingerprint.from("Вам понравился заказ?", null)
        val noisy = NotificationTemplateFingerprint.from("  ВАМ   понравился\nзаказ?  ", null)
        assertEquals(compact.templateId, noisy.templateId)
    }

    @Test
    fun `null and blank title plus text collapse to the same empty fingerprint`() {
        val empty = NotificationTemplateFingerprint.from(null, null)
        val blank = NotificationTemplateFingerprint.from("  ", "   ")
        assertEquals(empty.templateId, blank.templateId)
        assertEquals("", empty.preview)
        assertEquals(NotificationTemplateFingerprint.TEMPLATE_ID_HEX_LENGTH, empty.templateId.length)
    }

    @Test
    fun `preview is truncated to the documented limit`() {
        val longText = "скидка ".repeat(40)
        val fingerprint = NotificationTemplateFingerprint.from(longText, null)
        assertEquals(NotificationTemplateFingerprint.PREVIEW_MAX_LENGTH, fingerprint.preview.length)
        assertTrue(fingerprint.templateId.length == NotificationTemplateFingerprint.TEMPLATE_ID_HEX_LENGTH)
    }

    @Test
    fun `currency amounts collapse to a single placeholder`() {
        val dollars = NotificationTemplateFingerprint.from("Скидка \$12.99 на всё", null)
        val euros = NotificationTemplateFingerprint.from("Скидка \$50.00 на всё", null)
        assertEquals(dollars.templateId, euros.templateId)
        assertEquals("скидка \$# на всё", dollars.preview)
    }

    @Test
    fun `pickup copy with different weekday month time and amount shares a template`() {
        val sunday = NotificationTemplateFingerprint.from(
            "Товары в пункте выдачи",
            "Заберите их до воскресенья, 20 сентября, до 22:00. К оплате при получении — 211 ₽. Проверьте лимиты счёта в Ozon Банке",
        )
        val monday = NotificationTemplateFingerprint.from(
            "Товары в пункте выдачи",
            "Заберите их до понедельника, 3 октября, до 21:00. К оплате при получении — 50 ₽. Проверьте лимиты счёта в Ozon Банке",
        )
        assertEquals(sunday.templateId, monday.templateId)
        assertEquals(
            "товары в пункте выдачи заберите их до #, до #. к оплате при получении — # ₽. проверьте лимиты счёта в ozon банке",
            NotificationTemplateFingerprint.normalize(
                "Товары в пункте выдачи",
                "Заберите их до воскресенья, 20 сентября, до 22:00. К оплате при получении — 211 ₽. Проверьте лимиты счёта в Ozon Банке",
            ),
        )
    }

    @Test
    fun `relative days collapse like weekdays`() {
        val today = NotificationTemplateFingerprint.from("Скидка только сегодня", null)
        val tomorrow = NotificationTemplateFingerprint.from("Скидка только завтра", null)
        assertEquals(today.templateId, tomorrow.templateId)
        assertEquals("скидка только #", today.preview)
    }

    @Test
    fun `date words are not replaced inside longer words`() {
        val adjective = NotificationTemplateFingerprint.from("воскресенский собор", null)
        val weekday = NotificationTemplateFingerprint.from("воскресенье", null)
        assertNotEquals(adjective.templateId, weekday.templateId)
        assertEquals("воскресенский собор", adjective.preview)
        assertEquals("#", weekday.preview)
    }

    @Test
    fun `english pickup copy with different weekday month time and amount shares a template`() {
        val sunday = NotificationTemplateFingerprint.from(
            "Your order is ready",
            "Pick it up by Sunday, September 20, until 10:00 PM. Pay $12 on delivery.",
        )
        val monday = NotificationTemplateFingerprint.from(
            "Your order is ready",
            "Pick it up by Monday, October 3, until 9:00 PM. Pay $5 on delivery.",
        )
        assertEquals(sunday.templateId, monday.templateId)
        assertEquals(
            "your order is ready pick it up by #, until # pm. pay $# on delivery.",
            NotificationTemplateFingerprint.normalize(
                "Your order is ready",
                "Pick it up by Sunday, September 20, until 10:00 PM. Pay $12 on delivery.",
            ),
        )
    }

    @Test
    fun `english abbreviations and relative days collapse like full names`() {
        val abbreviated = NotificationTemplateFingerprint.from("Pickup Mon, Sep 20", null)
        val full = NotificationTemplateFingerprint.from("Pickup Friday, October 3", null)
        assertEquals(abbreviated.templateId, full.templateId)
        assertEquals("pickup #", abbreviated.preview)

        val today = NotificationTemplateFingerprint.from("Sale ends today", null)
        val tomorrow = NotificationTemplateFingerprint.from("Sale ends tomorrow", null)
        assertEquals(today.templateId, tomorrow.templateId)
        assertEquals("sale ends #", today.preview)
    }

    @Test
    fun `quoted listing titles in the same skeleton share a template`() {
        val title = "Истекает срок размещения"
        val sofa = "Завтра объявление «Диван угловой» опубликуется заново автоматически. " +
            "Если предложение неактуально, снимите его с публикации"
        val phone = "Завтра объявление «iPhone 13» опубликуется заново автоматически. " +
            "Если предложение неактуально, снимите его с публикации"
        val first = NotificationTemplateFingerprint.from(title, sofa)
        val second = NotificationTemplateFingerprint.from(title, phone)
        assertEquals(first.templateId, second.templateId)
        assertEquals(
            "истекает срок размещения # объявление # опубликуется заново автоматически. " +
                "если предложение неактуально, снимите его с публикации",
            NotificationTemplateFingerprint.normalize(title, sofa),
        )
    }

    @Test
    fun `straight and curly quotes collapse like guillemets`() {
        val tail = "опубликуется заново автоматически. Если предложение неактуально, снимите его с публикации"
        val guillemets = NotificationTemplateFingerprint.from(
            "Истекает срок размещения",
            "Завтра объявление «Диван» $tail",
        )
        val straight = NotificationTemplateFingerprint.from(
            "Истекает срок размещения",
            "Завтра объявление \"Лампа\" $tail",
        )
        val curly = NotificationTemplateFingerprint.from(
            "Истекает срок размещения",
            "Завтра объявление “Кресло” $tail",
        )
        assertEquals(guillemets.templateId, straight.templateId)
        assertEquals(guillemets.templateId, curly.templateId)
    }

    @Test
    fun `a quote that is the whole message stays in the fingerprint`() {
        val one = NotificationTemplateFingerprint.from("Иван", "«привет, как дела вечером?»")
        val two = NotificationTemplateFingerprint.from("Иван", "«совсем другое сообщение здесь»")
        assertNotEquals(one.templateId, two.templateId)
        assertEquals(
            "иван «привет, как дела вечером?»",
            NotificationTemplateFingerprint.normalize("Иван", "«привет, как дела вечером?»"),
        )
    }

    @Test
    fun `a short quote inside different chat texts stays different`() {
        val one = NotificationTemplateFingerprint.from("Иван", "Он сказал «привет» и ушёл")
        val two = NotificationTemplateFingerprint.from("Мария", "Она сказала «пока» и осталась дома")
        assertNotEquals(one.templateId, two.templateId)
        assertEquals(
            "иван он сказал «привет» и ушёл",
            NotificationTemplateFingerprint.normalize("Иван", "Он сказал «привет» и ушёл"),
        )
    }

    @Test
    fun `a quoted span longer than the cap is not masked`() {
        val title = "Истекает срок размещения"
        val tail = "опубликуется заново автоматически. Если предложение неактуально, снимите его с публикации"
        val longA = "а".repeat(121)
        val longB = "б".repeat(121)
        val first = NotificationTemplateFingerprint.from(title, "Завтра объявление «$longA» $tail")
        val second = NotificationTemplateFingerprint.from(title, "Завтра объявление «$longB» $tail")
        assertNotEquals(first.templateId, second.templateId)
    }

    @Test
    fun `english date words are not replaced inside longer words`() {
        val maybe = NotificationTemplateFingerprint.from("You maybe later", null)
        val may = NotificationTemplateFingerprint.from("Sale in May", null)
        assertNotEquals(maybe.templateId, may.templateId)
        assertEquals("you maybe later", maybe.preview)
        assertEquals("sale in #", may.preview)
    }
}
