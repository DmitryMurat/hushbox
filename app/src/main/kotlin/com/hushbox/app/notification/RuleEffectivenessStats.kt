package com.hushbox.app.notification

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.RuleEventCountRow
import com.hushbox.app.data.local.RuleKind

/** Фиксированная оценка времени, которое пользователь экономит на одном уведомлении, скрытом
 *  blacklist-правилом (не читая его) — задана константой, а не выведена из реальных данных о
 *  времени клика: для скрытых уведомлений такого времени по определению нет. */
const val TIME_SAVED_PER_HIDDEN_NOTIFICATION_MS = 10_000L

/**
 * Строка дашборда «Эффективность правил» на экране «Статистика» — сколько раз правило [rule]
 * сработало за период и сколько времени это ориентировочно сэкономило пользователю.
 * [estimatedTimeSavedMs] считается только для blacklist-правил ([RuleKind.BLACKLIST]) — они
 * реально избавляют пользователя от чтения уведомления; whitelist-правила лишь поднимают
 * приоритет уже показанного уведомления, времени не экономят.
 */
data class RuleEffectiveness(
    val rule: AppRuleEntity,
    val triggerCount: Int,
    val estimatedTimeSavedMs: Long,
)

/**
 * Чистая функция агрегации для дашборда «Эффективность правил» — [rules] уже загружены (whitelist
 * + blacklist вместе), [eventCounts] — число событий по (ruleId, eventType) за выбранный период
 * (см. [com.hushbox.app.data.local.NotificationEventDao.observeEventCountsByRule]). Правила без
 * единого срабатывания за период включаются в результат с `triggerCount = 0` и оседают в конец
 * сортировки — это тоже полезный сигнал («это правило никогда не сработало»).
 */
fun aggregateRuleEffectiveness(
    rules: List<AppRuleEntity>,
    eventCounts: List<RuleEventCountRow>,
): List<RuleEffectiveness> {
    val triggersByRuleId = eventCounts
        .filter { it.eventType == NotificationEventType.POSTED }
        .groupBy({ it.ruleId }, { it.count })
        .mapValues { (_, counts) -> counts.sum() }

    return rules
        .map { rule ->
            val triggerCount = triggersByRuleId[rule.id] ?: 0
            val estimatedTimeSavedMs = if (rule.kind == RuleKind.BLACKLIST) {
                triggerCount * TIME_SAVED_PER_HIDDEN_NOTIFICATION_MS
            } else {
                0L
            }
            RuleEffectiveness(rule, triggerCount, estimatedTimeSavedMs)
        }
        .sortedWith(compareByDescending<RuleEffectiveness> { it.estimatedTimeSavedMs }.thenByDescending { it.triggerCount })
}
