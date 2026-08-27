package com.hushbox.app.notification

import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.ui.NotificationListItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

data class AppCount(val packageName: String, val count: Int)

/** Число уведомлений с приоритетом [Priority.LOW] («Скрытые»), полученных за конкретный день —
 *  для графика тренда на экране «Статистика по событиям». Горизонт графика — последние
 *  [HIDDEN_CHART_WINDOW_DAYS] дней (может быть короче общего [Statistics.windowDays]). */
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

/** Скор полезности приложения (0..100) на вкладке «Рейтинг приложений» экрана «Статистика» —
 *  см. [aggregateAppUsefulness] для формулы. Компоненты хранятся отдельно от итогового [score],
 *  чтобы UI мог показать разбивку (например, при drill-down на конкретное приложение). */
data class AppUsefulness(
    val packageName: String,
    val score: Int,
    val ctr: Double,
    val avgTimeToClickMs: Long?,
    val criticalShare: Double,
    val dismissRate: Double,
)

/** [windowDays] — реальный горизонт, за который считалась статистика (см. [aggregateStatistics]):
 *  не всегда ровно 30 — если [RetentionStore.retentionDays] меньше, данные за 30 дней всё равно
 *  физически не хранятся (см. [NotificationRetentionRunner]), поэтому окно ужимается до него. */
data class Statistics(
    val topApps: List<AppCount>,
    val topDismissedChannels: List<DismissedChannel>,
    val windowDays: Int,
    val hiddenPerDay: List<DailyHiddenCount>,
    val appUsefulness: List<AppUsefulness>,
)

private const val TOP_APPS_LIMIT = 10
private const val TOP_DISMISSED_CHANNELS_LIMIT = 10

/** Горизонт графика «Скрытые уведомления» — короче общего окна статистики ([windowDays]),
 *  чтобы бары оставались читаемыми на маленьком экране. */
private const val HIDDEN_CHART_WINDOW_DAYS = 14

/** Ниже этого суммарного числа open+dismiss событий приложение не попадает в рейтинг полезности —
 *  та же логика, что и у [MIN_DISMISSALS]: на 1-2 событиях CTR/dismissRate — это 0% либо 100%,
 *  что выглядело бы как категоричная оценка на статистически незначимой выборке. */
private const val MIN_USEFULNESS_EVENTS = 5.0

/** Время до клика дольше этого считается одинаково "медленным" (компонент вклада в скор
 *  дальше не падает) — без потолка одно уведомление, открытое через сутки, потянуло бы
 *  нормализованное значение далеко за пределы разумного диапазона остальных приложений. */
private const val MAX_TIME_TO_CLICK_MS = 24 * 60 * 60 * 1000L

// Веса компонентов скора полезности, сумма = 1.0 — см. doc-комментарий [aggregateAppUsefulness].
private const val WEIGHT_CTR = 0.4
private const val WEIGHT_TIME_TO_CLICK = 0.2
private const val WEIGHT_CRITICAL_SHARE = 0.2
private const val WEIGHT_NOT_DISMISSED = 0.2

/** Ниже этого числа смахиваний канал не попадает в топ — иначе один случайный свайп единственного
 *  уведомления (100% dismiss rate на выборке из одного) обгонял бы каналы с устойчивым паттерном
 *  на десятках событий. */
private const val MIN_DISMISSALS = 5.0

/** Чистая функция агрегации для экрана «Статистика по событиям» — уже обогащённые [items]
 * (приоритет вычислен [NotificationEnricher]), сортировка/группировка без обращения к БД.
 * [affinities] — отдельный источник (`app_affinity`) для [DismissedChannel], не связан с [items].
 * Для горячего пути UI см. [aggregateStatisticsFromAggregates] (SQL COUNT/GROUP BY). */
fun aggregateStatistics(
    items: List<NotificationListItem>,
    windowDays: Int = DEFAULT_RETENTION_DAYS,
    topAppsLimit: Int = TOP_APPS_LIMIT,
    affinities: List<AppAffinityEntity> = emptyList(),
    topDismissedChannelsLimit: Int = TOP_DISMISSED_CHANNELS_LIMIT,
    minDismissals: Double = MIN_DISMISSALS,
    avgTimeToClickByPackage: Map<String, Long> = emptyMap(),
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

    val earliestItemDay = items.minOfOrNull { Instant.ofEpochMilli(it.notification.postedAt).atZone(zoneId).toLocalDate() }
    val hiddenByDay = items
        .filter { it.priority == Priority.LOW }
        .groupingBy { Instant.ofEpochMilli(it.notification.postedAt).atZone(zoneId).toLocalDate() }
        .eachCount()
    val criticalShareByPackage = items
        .groupBy { it.notification.packageName }
        .mapValues { (_, packageItems) ->
            packageItems.count { it.notification.correctedPriority == Priority.IMPORTANT }.toDouble() / packageItems.size
        }

    return aggregateStatisticsFromAggregates(
        topApps = topApps,
        windowDays = windowDays,
        affinities = affinities,
        topDismissedChannelsLimit = topDismissedChannelsLimit,
        minDismissals = minDismissals,
        avgTimeToClickByPackage = avgTimeToClickByPackage,
        hiddenByDay = hiddenByDay,
        earliestItemDay = earliestItemDay,
        criticalShareByPackage = criticalShareByPackage,
        now = now,
        zoneId = zoneId,
    )
}

/**
 * Агрегация из уже посчитанных SQL-строк (см. [NotificationDao.observeTopPackageCounts] и соседние
 * запросы) — без тысяч [NotificationListItem] в памяти на каждый тик InvalidationTracker.
 */
fun aggregateStatisticsFromAggregates(
    topApps: List<AppCount>,
    windowDays: Int = DEFAULT_RETENTION_DAYS,
    affinities: List<AppAffinityEntity> = emptyList(),
    topDismissedChannelsLimit: Int = TOP_DISMISSED_CHANNELS_LIMIT,
    minDismissals: Double = MIN_DISMISSALS,
    avgTimeToClickByPackage: Map<String, Long> = emptyMap(),
    hiddenByDay: Map<LocalDate, Int> = emptyMap(),
    earliestItemDay: LocalDate? = null,
    criticalShareByPackage: Map<String, Double> = emptyMap(),
    now: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): Statistics {
    val topDismissedChannels = affinities
        .filter { it.dismissals >= minDismissals }
        .map { DismissedChannel(it.packageName, it.channelId, it.opens, it.dismissals) }
        .sortedWith(compareByDescending<DismissedChannel> { it.dismissRate }.thenByDescending { it.dismissals })
        .take(topDismissedChannelsLimit)

    val today = Instant.ofEpochMilli(now).atZone(zoneId).toLocalDate()
    val windowStart = today.minusDays((windowDays.coerceAtLeast(1) - 1).toLong())
    val hiddenChartDays = minOf(HIDDEN_CHART_WINDOW_DAYS, windowDays.coerceAtLeast(1))
    val hiddenChartWindowStart = maxOf(windowStart, today.minusDays((hiddenChartDays - 1).toLong()))
    val firstDay = earliestItemDay?.let { maxOf(it, hiddenChartWindowStart) } ?: hiddenChartWindowStart
    val hiddenPerDay = generateSequence(firstDay) { it.plusDays(1) }
        .takeWhile { !it.isAfter(today) }
        .map { date -> DailyHiddenCount(date, hiddenByDay[date] ?: 0) }
        .toList()

    val appUsefulness = aggregateAppUsefulness(
        affinities = affinities,
        criticalShareByPackage = criticalShareByPackage,
        avgTimeToClickByPackage = avgTimeToClickByPackage,
    )

    return Statistics(topApps, topDismissedChannels, windowDays, hiddenPerDay, appUsefulness)
}

/**
 * Скор полезности приложения — взвешенная сумма четырёх нормализованных компонент (0..1),
 * умноженная на 100: доля кликов от показов (CTR), скорость клика (чем быстрее, тем важнее
 * было уведомление), доля вручную помеченных важными ([Priority.IMPORTANT] через reclassify,
 * см. [NotificationEntity.correctedPriority]) и штраф за долю смахнутых без открытия. Веса и
 * формула — объяснимая эвристика, а не ML-модель: пользователь должен понимать, почему у
 * приложения именно такой скор (см. константы `WEIGHT_*`/[MAX_TIME_TO_CLICK_MS] выше).
 *
 * [affinities] — тот же источник (`app_affinity`), что и у [DismissedChannel], но здесь
 * суммируется по всем каналам приложения (а не по паре пакет+канал) — рейтинг оценивает
 * приложение целиком. [avgTimeToClickByPackage] — из отдельного источника
 * (`notification_events`, см. [com.hushbox.app.data.local.NotificationEventDao.observeAvgTimeToClickByPackage]);
 * `null` для пакета означает отсутствие открытий вовсе.
 */
fun aggregateAppUsefulness(
    affinities: List<AppAffinityEntity>,
    criticalShareByPackage: Map<String, Double>,
    avgTimeToClickByPackage: Map<String, Long> = emptyMap(),
    minEvents: Double = MIN_USEFULNESS_EVENTS,
): List<AppUsefulness> {
    val engagementByPackage = affinities
        .groupBy { it.packageName }
        .mapValues { (_, channelAffinities) ->
            channelAffinities.sumOf { it.opens } to channelAffinities.sumOf { it.dismissals }
        }

    return engagementByPackage
        .filterValues { (opens, dismissals) -> opens + dismissals >= minEvents }
        .map { (packageName, engagement) ->
            val (opens, dismissals) = engagement
            val ctr = opens / (opens + dismissals)
            val dismissRate = dismissals / (opens + dismissals)
            val avgTimeToClickMs = avgTimeToClickByPackage[packageName]
            val normalizedTimeToClick = avgTimeToClickMs
                ?.let { (it.toDouble() / MAX_TIME_TO_CLICK_MS).coerceIn(0.0, 1.0) }
                ?: 1.0
            val criticalShare = criticalShareByPackage[packageName] ?: 0.0
            val score = (
                WEIGHT_CTR * ctr +
                    WEIGHT_TIME_TO_CLICK * (1 - normalizedTimeToClick) +
                    WEIGHT_CRITICAL_SHARE * criticalShare +
                    WEIGHT_NOT_DISMISSED * (1 - dismissRate)
                ) * 100
            AppUsefulness(
                packageName = packageName,
                score = score.roundToInt(),
                ctr = ctr,
                avgTimeToClickMs = avgTimeToClickMs,
                criticalShare = criticalShare,
                dismissRate = dismissRate,
            )
        }
        .sortedByDescending { it.score }
}

/** Обратная совместимость для тестов, которые передают полный список items. */
fun aggregateAppUsefulness(
    items: List<NotificationListItem>,
    affinities: List<AppAffinityEntity>,
    avgTimeToClickByPackage: Map<String, Long> = emptyMap(),
    minEvents: Double = MIN_USEFULNESS_EVENTS,
): List<AppUsefulness> {
    val criticalShareByPackage = items
        .groupBy { it.notification.packageName }
        .mapValues { (_, packageItems) ->
            packageItems.count { it.notification.correctedPriority == Priority.IMPORTANT }.toDouble() / packageItems.size
        }
    return aggregateAppUsefulness(affinities, criticalShareByPackage, avgTimeToClickByPackage, minEvents)
}

internal const val STATISTICS_TOP_APPS_LIMIT = TOP_APPS_LIMIT
