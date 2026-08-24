package com.hushbox.app.data.repository

/**
 * Общая проверка текстового условия правил (см. `AppRuleEntity.textPattern` — одно поле на оба
 * kind, WHITELIST и BLACKLIST) — регистронезависимое вхождение подстроки в заголовок
 * или текст уведомления (ищем по объединению обоих полей, а не по каждому отдельно: пользователю
 * неважно, в каком именно поле встретилась строка). `null`/пустой [pattern] — правило без
 * текстового условия, совпадает всегда (прежнее поведение "только пакет+канал"), независимо от
 * [negated]. [negated] (см. `AppRuleEntity.isNegated`) инвертирует результат при непустом
 * [pattern] — правило матчится, когда подстрока НЕ найдена.
 */
internal fun matchesTextPattern(pattern: String?, title: String?, text: String?, negated: Boolean = false): Boolean {
    if (pattern.isNullOrBlank()) return true
    val haystack = listOfNotNull(title, text).joinToString(" ")
    val contains = haystack.contains(pattern, ignoreCase = true)
    return if (negated) !contains else contains
}

/**
 * Нормализация textPattern для сравнения "тот же текст" при проверке дубликата правила
 * (см. `AppRuleRepository.ruleExists`) — без учёта
 * регистра и краевых пробелов, пустая строка приравнивается к отсутствию условия (`null`),
 * т.к. форма ([com.hushbox.app.ui.RuleFormSheet]) сохраняет пустой ввод как `null`.
 */
internal fun normalizeTextPattern(pattern: String?): String? =
    pattern?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()
