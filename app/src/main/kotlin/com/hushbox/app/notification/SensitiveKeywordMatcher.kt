package com.hushbox.app.notification

/**
 * Дешёвая эвристика на regex вместо ML: помечает уведомления, которые почти наверняка требуют
 * немедленного внимания — одноразовые коды, подтверждения, номера заказов/доставок.
 * Ложные срабатывания допустимы (сигнал используется как один из нескольких приоров
 * в [NotificationClassifier], не как единственный источник истины).
 */
object SensitiveKeywordMatcher {

    private val PATTERNS = listOf(
        Regex("(?i)\\b(otp|one[- ]time (code|password)|verification code|confirmation code)\\b"),
        Regex("(?i)(код подтверждения|одноразовый код|проверочный код|код доступа)"),
        Regex("(?i)\\b(order (number|#)|tracking number)\\b"),
        Regex("(?i)(номер заказа|номер отслеживания|трек-номер)"),
    )

    fun matches(title: String?, text: String?): Boolean {
        val combined = listOfNotNull(title, text).joinToString(separator = " ")
        if (combined.isBlank()) return false
        return PATTERNS.any { it.containsMatchIn(combined) }
    }
}
