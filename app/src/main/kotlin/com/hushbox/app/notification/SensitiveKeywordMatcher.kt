package com.hushbox.app.notification

/**
 * Дешёвая эвристика на regex вместо ML: помечает уведомления, которые почти наверняка требуют
 * немедленного внимания — одноразовые коды, подтверждения, номера заказов/доставок.
 * Ложные срабатывания допустимы (сигнал используется как один из нескольких приоров
 * в [NotificationClassifier], не как единственный источник истины).
 */
object SensitiveKeywordMatcher {

    // (?iu), не (?i): plain CASE_INSENSITIVE в JVM regex по умолчанию складывает регистр
    // только для ASCII — без Unicode-флага кириллица (заглавные "Код"/"Номер" и т.п.) не совпадёт.
    private val PATTERNS = listOf(
        Regex("(?iu)\\b(otp|one[- ]time (code|password)|verification code|confirmation code)\\b"),
        Regex("(?iu)(код подтверждения|одноразовый код|проверочный код|код доступа)"),
        Regex("(?iu)\\b(order (number|#)|tracking number)\\b"),
        Regex("(?iu)(номер заказа|номер отслеживания|трек-номер)"),
    )

    fun matches(title: String?, text: String?): Boolean {
        val combined = listOfNotNull(title, text).joinToString(separator = " ")
        if (combined.isBlank()) return false
        return PATTERNS.any { it.containsMatchIn(combined) }
    }
}
