package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppRuleEntity

/**
 * Тот же алгоритм выбора правила, что и [com.hushbox.app.data.local.AppRuleDao.findEnabledCandidates]
 * (канал точнее сентинела "Все каналы", внутри канала правило с textPattern приоритетнее общего) +
 * [matchesTextPattern], но по уже загруженному в память списку правил одного [com.hushbox.app.data.local.RuleKind]
 * вместо отдельного suspend-запроса к Room на каждый вызов — источник для кэша в
 * [BaseAppRuleRepositoryImpl] и для пакетного расчёта в [com.hushbox.app.notification.HushboxStatusNotifier].
 * [rules] может быть как уже отфильтрован по `enabled == true`, так и нет — фильтрация здесь
 * идемпотентна.
 */
internal fun findMatchingRuleInMemory(
    rules: List<AppRuleEntity>,
    packageName: String?,
    channelId: String?,
    title: String?,
    text: String?,
): AppRuleEntity? {
    if (packageName == null) return null
    val effectiveChannelId = channelId ?: AppRuleEntity.ALL_CHANNELS_ID
    val candidates = rules
        .asSequence()
        .filter { it.enabled && it.packageName == packageName && (it.channelId == effectiveChannelId || it.channelId == AppRuleEntity.ALL_CHANNELS_ID) }
        .sortedWith(
            compareByDescending<AppRuleEntity> { it.channelId == effectiveChannelId }
                .thenByDescending { it.textPattern != null },
        )
    return candidates.firstOrNull { matchesTextPattern(it.textPattern, title, text, it.isNegated) }
}

/**
 * Совпавшее правило **без** текстового условия — для hide до чтения extras.
 * Нельзя звать [findMatchingRuleInMemory] с пустыми title/text: negated-pattern
 * на пустом haystack ложно сматчится.
 */
internal fun findUnconditionalMatchingRuleInMemory(
    rules: List<AppRuleEntity>,
    packageName: String?,
    channelId: String?,
): AppRuleEntity? {
    if (packageName == null) return null
    val effectiveChannelId = channelId ?: AppRuleEntity.ALL_CHANNELS_ID
    return rules
        .asSequence()
        .filter {
            it.enabled &&
                it.packageName == packageName &&
                (it.channelId == effectiveChannelId || it.channelId == AppRuleEntity.ALL_CHANNELS_ID) &&
                it.textPattern.isNullOrBlank()
        }
        .sortedByDescending { it.channelId == effectiveChannelId }
        .firstOrNull()
}

/** Есть ли включённое правило с непустым textPattern на этот пакет+канал (или «Все каналы»). */
internal fun hasTextPatternRuleCandidateInMemory(
    rules: List<AppRuleEntity>,
    packageName: String?,
    channelId: String?,
): Boolean {
    if (packageName == null) return false
    val effectiveChannelId = channelId ?: AppRuleEntity.ALL_CHANNELS_ID
    return rules.any {
        it.enabled &&
            it.packageName == packageName &&
            (it.channelId == effectiveChannelId || it.channelId == AppRuleEntity.ALL_CHANNELS_ID) &&
            !it.textPattern.isNullOrBlank()
    }
}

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
