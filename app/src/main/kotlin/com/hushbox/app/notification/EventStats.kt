package com.hushbox.app.notification

import com.hushbox.app.ui.NotificationListItem

data class AppCount(val packageName: String, val count: Int)

/** [windowDays] — реальный горизонт, за который считалась статистика (см. [aggregateEventStats]):
 *  не всегда ровно 30 — если [RetentionStore.retentionDays] меньше, данные за 30 дней всё равно
 *  физически не хранятся (см. [NotificationRetentionRunner]), поэтому окно ужимается до него. */
data class EventStats(val topApps: List<AppCount>, val windowDays: Int) {
    companion object {
        val EMPTY = EventStats(topApps = emptyList(), windowDays = DEFAULT_RETENTION_DAYS)
    }
}

private const val TOP_APPS_LIMIT = 10

/** Чистая функция агрегации для экрана «Статистика по событиям» — уже обогащённые [items]
 * (приоритет вычислен [NotificationEnricher]), сортировка/группировка без обращения к БД. */
fun aggregateEventStats(
    items: List<NotificationListItem>,
    windowDays: Int = DEFAULT_RETENTION_DAYS,
    topAppsLimit: Int = TOP_APPS_LIMIT,
): EventStats {
    val topApps = items
        .groupingBy { it.notification.packageName }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .take(topAppsLimit)
        .map { AppCount(it.key, it.value) }

    return EventStats(topApps, windowDays)
}
