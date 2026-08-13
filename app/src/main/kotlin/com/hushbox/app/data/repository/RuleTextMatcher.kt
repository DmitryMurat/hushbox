package com.hushbox.app.data.repository

/**
 * Общая проверка текстового условия правил (см. `AppRuleEntity.textPattern`,
 * `AppBlacklistRuleEntity.textPattern`) — регистронезависимое вхождение подстроки в заголовок
 * или текст уведомления (ищем по объединению обоих полей, а не по каждому отдельно: пользователю
 * неважно, в каком именно поле встретилась строка). `null`/пустой [pattern] — правило без
 * текстового условия, совпадает всегда (прежнее поведение "только пакет+канал").
 */
internal fun matchesTextPattern(pattern: String?, title: String?, text: String?): Boolean {
    if (pattern.isNullOrBlank()) return true
    val haystack = listOfNotNull(title, text).joinToString(" ")
    return haystack.contains(pattern, ignoreCase = true)
}
