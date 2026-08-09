package com.hushbox.app.notification

import com.hushbox.app.ui.NotificationListItem

data class AppCount(val packageName: String, val count: Int)

/** Ровно 24 элемента (индекс = час 0-23), даже если за какой-то час не было уведомлений. */
data class HourCount(val hour: Int, val count: Int)

data class PriorityCounts(val critical: Int, val important: Int, val low: Int, val system: Int) {
    val total: Int get() = critical + important + low + system
}

data class EventStats(
    val topApps: List<AppCount>,
    val byHour: List<HourCount>,
    val priorityCounts: PriorityCounts,
) {
    companion object {
        val EMPTY = EventStats(
            topApps = emptyList(),
            byHour = (0..23).map { HourCount(it, 0) },
            priorityCounts = PriorityCounts(0, 0, 0, 0),
        )
    }
}

private const val TOP_APPS_LIMIT = 10

/** Чистая функция агрегации для экрана «Статистика по событиям» — уже обогащённые [items]
 * (приоритет вычислен [NotificationEnricher]), сортировка/группировка без обращения к БД. */
fun aggregateEventStats(items: List<NotificationListItem>, topAppsLimit: Int = TOP_APPS_LIMIT): EventStats {
    val topApps = items
        .groupingBy { it.notification.packageName }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .take(topAppsLimit)
        .map { AppCount(it.key, it.value) }

    val countByHour = items
        .groupingBy { hourOfDay(it.notification.postedAt) }
        .eachCount()
    val byHour = (0..23).map { HourCount(it, countByHour[it] ?: 0) }

    val priorityCounts = PriorityCounts(
        critical = items.count { it.priority == Priority.CRITICAL },
        important = items.count { it.priority == Priority.IMPORTANT },
        low = items.count { it.priority == Priority.LOW },
        system = items.count { it.priority == Priority.SYSTEM },
    )

    return EventStats(topApps, byHour, priorityCounts)
}
