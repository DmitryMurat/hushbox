package com.hushbox.app.notification

import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.ui.NotificationListItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class AppCount(val packageName: String, val count: Int)

/** Число уведомлений с приоритетом [Priority.LOW] («Скрытые»), полученных за конкретный день —
 *  для графика тренда на экране «Статистика по событиям». */
data class DailyHiddenCount(val date: LocalDate, val count: Int)

/** Пара приложение+канал среди тех, что чаще всего смахивают не открывая — кандидат на правило
 *  в RulesScreen. Источник — уже накопленный [AppAffinityEntity], без сбора новой телеметрии. */
data class DismissedChannel(
    val packageName: String,
    val channelId: String,
    val opens: Double,
    val dismissals: Double,
) {
    val dismissRate: Double get() = dismissals / (opens + dismissals)
}

/** [windowDays] — реальный горизонт, за который считалась статистика (см. [aggregateStatistics]):
 *  не всегда ровно 30 — если [RetentionStore.retentionDays] меньше, данные за 30 дней всё равно
 *  физически не хранятся (см. [NotificationRetentionRunner]), поэтому окно ужимается до него. */
data class Statistics(
    val topApps: List<AppCount>,
    val topDismissedChannels: List<DismissedChannel>,
    val windowDays: Int,
    val hiddenPerDay: List<DailyHiddenCount>,
)

private const val TOP_APPS_LIMIT = 10
private const val TOP_DISMISSED_CHANNELS_LIMIT = 10

/** Ниже этого числа смахиваний канал не попадает в топ — иначе один случайный свайп единственного
 *  уведомления (100% dismiss rate на выборке из одного) обгонял бы каналы с устойчивым паттерном
 *  на десятках событий. */
private const val MIN_DISMISSALS = 5.0

/** Чистая функция агрегации для экрана «Статистика по событиям» — уже обогащённые [items]
 * (приоритет вычислен [NotificationEnricher]), сортировка/группировка без обращения к БД.
 * [affinities] — отдельный источник (`app_affinity`) для [DismissedChannel], не связан с [items]. */
fun aggregateStatistics(
    items: List<NotificationListItem>,
    windowDays: Int = DEFAULT_RETENTION_DAYS,
    topAppsLimit: Int = TOP_APPS_LIMIT,
    affinities: List<AppAffinityEntity> = emptyList(),
    topDismissedChannelsLimit: Int = TOP_DISMISSED_CHANNELS_LIMIT,
    minDismissals: Double = MIN_DISMISSALS,
    now: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): Statistics {
    val topApps = items
        .groupingBy { it.notification.packageName }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .take(topAppsLimit)
        .map { AppCount(it.key, it.value) }

    val topDismissedChannels = affinities
        .filter { it.dismissals >= minDismissals }
        .map { DismissedChannel(it.packageName, it.channelId, it.opens, it.dismissals) }
        .sortedWith(compareByDescending<DismissedChannel> { it.dismissRate }.thenByDescending { it.dismissals })
        .take(topDismissedChannelsLimit)

    val today = Instant.ofEpochMilli(now).atZone(zoneId).toLocalDate()
    val windowStart = today.minusDays((windowDays.coerceAtLeast(1) - 1).toLong())
    // Не показываем дни до первого уведомления в БД (в пределах окна) — иначе если приложение
    // стоит меньше windowDays, в начале графика были бы пустые дни, когда сбора данных ещё не
    // было, что выглядело бы как "0 скрытых", а не "данных нет".
    val earliestItemDay = items.minOfOrNull { Instant.ofEpochMilli(it.notification.postedAt).atZone(zoneId).toLocalDate() }
    val firstDay = earliestItemDay?.let { maxOf(it, windowStart) } ?: windowStart
    val hiddenByDay = items
        .filter { it.priority == Priority.LOW }
        .groupingBy { Instant.ofEpochMilli(it.notification.postedAt).atZone(zoneId).toLocalDate() }
        .eachCount()
    val hiddenPerDay = generateSequence(firstDay) { it.plusDays(1) }
        .takeWhile { !it.isAfter(today) }
        .map { date -> DailyHiddenCount(date, hiddenByDay[date] ?: 0) }
        .toList()

    return Statistics(topApps, topDismissedChannels, windowDays, hiddenPerDay)
}
