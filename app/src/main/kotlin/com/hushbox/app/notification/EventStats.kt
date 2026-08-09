package com.hushbox.app.notification

import com.hushbox.app.ui.NotificationListItem

data class AppCount(val packageName: String, val count: Int)

data class EventStats(val topApps: List<AppCount>) {
    companion object {
        val EMPTY = EventStats(topApps = emptyList())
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

    return EventStats(topApps)
}
