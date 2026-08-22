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
 * Строка дашборда «Эффективность правил» на экране «Статистика» — сколько раз сработали правила
 * приложения [packageName] списка [kind] за период и сколько времени это ориентировочно
 * сэкономило. Несколько правил одного приложения и типа списка (разные каналы/textPattern)
 * объединяются в одну строку — пользователю важно, сколько сэкономил blacklist для приложения в
 * целом, а не отдельно по каждому текстовому условию; whitelist и blacklist одного приложения при
 * этом остаются двумя разными строками, так как это разные, не связанные между собой действия.
 * [estimatedTimeSavedMs] считается только для [RuleKind.BLACKLIST] — эти правила реально избавляют
 * пользователя от чтения уведомления; whitelist-правила лишь поднимают приоритет уже показанного
 * уведомления, времени не экономят.
 */
data class AppRuleEffectiveness(
    val packageName: String,
    val kind: RuleKind,
    val triggerCount: Int,
    val estimatedTimeSavedMs: Long,
)

/**
 * Чистая функция агрегации для дашборда «Эффективность правил» — [rules] уже загружены (whitelist
 * + blacklist вместе), [eventCounts] — число событий по (ruleId, eventType) за выбранный период
 * (см. [com.hushbox.app.data.local.NotificationEventDao.observeEventCountsByRule]). Приложения без
 * единого срабатывания за период включаются в результат с `triggerCount = 0` и оседают в конец
 * сортировки — это тоже полезный сигнал («это правило никогда не сработало»).
 *
 * Сортировка — по убыванию числа срабатываний, при равенстве по имени пакета. Финальная сортировка
 * по отображаемому названию приложения (а не по имени пакета) — забота UI-слоя ([StatisticsScreen]),
 * т.к. только он умеет резолвить `PackageManager`-лейблы; здесь важна лишь детерминированность для
 * тестов.
 */
fun aggregateRuleEffectiveness(
    rules: List<AppRuleEntity>,
    eventCounts: List<RuleEventCountRow>,
): List<AppRuleEffectiveness> {
    val triggersByRuleId = eventCounts
        .filter { it.eventType == NotificationEventType.POSTED }
        .groupBy({ it.ruleId }, { it.count })
        .mapValues { (_, counts) -> counts.sum() }

    return rules
        .groupBy { it.packageName to it.kind }
        .map { (key, rulesForApp) ->
            val (packageName, kind) = key
            val triggerCount = rulesForApp.sumOf { triggersByRuleId[it.id] ?: 0 }
            val estimatedTimeSavedMs = if (kind == RuleKind.BLACKLIST) {
                triggerCount * TIME_SAVED_PER_HIDDEN_NOTIFICATION_MS
            } else {
                0L
            }
            AppRuleEffectiveness(packageName, kind, triggerCount, estimatedTimeSavedMs)
        }
        .sortedWith(compareByDescending<AppRuleEffectiveness> { it.triggerCount }.thenBy { it.packageName })
}
