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
        Regex("(?iu)(код подтверждения|одноразовый код|проверочный код|код доступа|одноразов(?:ый|ые)\\s+парол(?:ь|и|я)?)"),
        // «Никому не сообщайте/говорите … код» и зеркально «код … никому» — типичный OTP-баннер.
        Regex("(?iu)никому\\s+не\\s+(сообщайте|говорите).{0,40}код"),
        Regex("(?iu)код.{0,40}никому"),
        // Смена пароля / регистрация устройства — auth, не сервисные фразы (тревога, Eva, оплата).
        Regex("(?iu)(изменение|смена|сменен|сменён)\\s+парол"),
        Regex("(?iu)(зарегистрировано\\s+устройство|регистрация\\s+устройства)"),
        // Заказ/трек-номер: фраза сама по себе — не сигнал, критично только когда рядом
        // реально стоит сам номер (цифры/буквенно-цифровой трек-код), а не общее упоминание.
        Regex("(?iu)\\b(order (number|#)|tracking number)\\b\\s*[:#]?\\s*\\w*\\d"),
        Regex("(?iu)(номер заказа|номер отслеживания|трек-номер)\\s*[:#№]?\\s*\\w*\\d"),
    )

    fun matches(title: String?, text: String?): Boolean {
        val combined = listOfNotNull(title, text).joinToString(separator = " ")
        if (combined.isBlank()) return false
        return PATTERNS.any { it.containsMatchIn(combined) }
    }
}
