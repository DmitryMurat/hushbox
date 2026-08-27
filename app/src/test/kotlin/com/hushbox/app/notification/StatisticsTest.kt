package com.hushbox.app.notification

import com.hushbox.app.data.local.AppAffinityEntity
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test

class StatisticsTest {

    private val zoneId = ZoneId.systemDefault()

    private fun millisOn(day: Int, hour: Int = 12) = Calendar.getInstance().apply {
        set(2026, Calendar.JANUARY, day, hour, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun dayOf(day: Int) = LocalDate.of(2026, 1, day)

    private fun affinity(packageName: String, channelId: String, opens: Double, dismissals: Double) =
        AppAffinityEntity(
            packageName = packageName,
            channelId = channelId,
            opens = opens,
            dismissals = dismissals,
            score = opens / (opens + dismissals),
            updatedAt = 0L,
        )

    @Test
    fun `empty aggregates produce zeroed stats`() {
        val stats = aggregateStatisticsFromAggregates(topApps = emptyList())
        assertEquals(emptyList<AppCount>(), stats.topApps)
        assertEquals(emptyList<DismissedChannel>(), stats.topDismissedChannels)
    }

    @Test
    fun `channels below minimum dismissal count are excluded regardless of rate`() {
        val affinities = listOf(
            // высокий dismiss rate, но всего 4 смахивания — не набрал порог
            affinity("a", "promo", opens = 0.0, dismissals = 4.0),
            affinity("b", "news", opens = 0.0, dismissals = 5.0),
        )
        val stats = aggregateStatisticsFromAggregates(topApps = emptyList(), affinities = affinities, minDismissals = 5.0)
        assertEquals(listOf(DismissedChannel("b", "news", 0.0, 5.0)), stats.topDismissedChannels)
    }

    @Test
    fun `dismissed channels sorted by dismiss rate then by dismissal count, and limited`() {
        val affinities = listOf(
            affinity("a", "promo", opens = 1.0, dismissals = 9.0),
            affinity("b", "news", opens = 0.0, dismissals = 10.0),
            affinity("c", "digest", opens = 0.0, dismissals = 5.0),
            affinity("d", "chat", opens = 8.0, dismissals = 6.0),
        )
        val stats = aggregateStatisticsFromAggregates(
            topApps = emptyList(),
            affinities = affinities,
            topDismissedChannelsLimit = 3,
            minDismissals = 5.0,
        )
        assertEquals(
            listOf(
                DismissedChannel("b", "news", 0.0, 10.0),
                DismissedChannel("c", "digest", 0.0, 5.0),
                DismissedChannel("a", "promo", 1.0, 9.0),
            ),
            stats.topDismissedChannels,
        )
    }

    @Test
    fun `top apps are passed through as-is (SQL already sorted and limited them)`() {
        val topApps = listOf(AppCount("a", 3), AppCount("b", 2))
        val stats = aggregateStatisticsFromAggregates(topApps = topApps)
        assertEquals(topApps, stats.topApps)
    }

    @Test
    fun `hidden per day fills days without events with zero`() {
        val hiddenByDay = mapOf(dayOf(1) to 2, dayOf(3) to 1)
        val stats = aggregateStatisticsFromAggregates(
            topApps = emptyList(),
            windowDays = 3,
            hiddenByDay = hiddenByDay,
            earliestItemDay = dayOf(1),
            now = millisOn(day = 3),
            zoneId = zoneId,
        )

        assertEquals(
            listOf(
                DailyHiddenCount(LocalDate.of(2026, 1, 1), 2),
                DailyHiddenCount(LocalDate.of(2026, 1, 2), 0),
                DailyHiddenCount(LocalDate.of(2026, 1, 3), 1),
            ),
            stats.hiddenPerDay,
        )
    }

    @Test
    fun `hidden per day is a single zero day when window has one day and no events`() {
        val stats = aggregateStatisticsFromAggregates(
            topApps = emptyList(),
            windowDays = 1,
            now = millisOn(day = 1),
            zoneId = zoneId,
        )
        assertEquals(listOf(DailyHiddenCount(LocalDate.of(2026, 1, 1), 0)), stats.hiddenPerDay)
    }

    @Test
    fun `hidden per day starts at the earliest notification day, not the start of the window`() {
        // приложение стоит только 3 дня — записей за day 1 и 2 в БД нет вовсе (earliestItemDay = day 3)
        val stats = aggregateStatisticsFromAggregates(
            topApps = emptyList(),
            windowDays = 5,
            hiddenByDay = mapOf(dayOf(4) to 1, dayOf(5) to 1),
            earliestItemDay = dayOf(3),
            now = millisOn(day = 5),
            zoneId = zoneId,
        )

        assertEquals(
            listOf(
                DailyHiddenCount(LocalDate.of(2026, 1, 3), 0),
                DailyHiddenCount(LocalDate.of(2026, 1, 4), 1),
                DailyHiddenCount(LocalDate.of(2026, 1, 5), 1),
            ),
            stats.hiddenPerDay,
        )
    }

    @Test
    fun `app usefulness excludes packages below the minimum event count`() {
        val affinities = listOf(
            // 4 события суммарно — не набрал порог
            affinity("a", "chat", opens = 3.0, dismissals = 1.0),
            affinity("b", "chat", opens = 3.0, dismissals = 2.0),
        )
        val usefulness = aggregateAppUsefulness(affinities, emptyMap(), minEvents = 5.0)
        assertEquals(listOf("b"), usefulness.map { it.packageName })
    }

    @Test
    fun `app usefulness sums engagement across channels of the same package`() {
        val affinities = listOf(
            affinity("a", "chat", opens = 4.0, dismissals = 0.0),
            affinity("a", "promo", opens = 0.0, dismissals = 4.0),
        )
        val usefulness = aggregateAppUsefulness(affinities, emptyMap(), minEvents = 5.0)
        assertEquals(1, usefulness.size)
        assertEquals(0.5, usefulness.single().ctr, 0.0001)
    }

    @Test
    fun `app usefulness is sorted by score descending`() {
        val affinities = listOf(
            affinity("noisy", "chat", opens = 1.0, dismissals = 9.0),
            affinity("useful", "chat", opens = 9.0, dismissals = 1.0),
        )
        val usefulness = aggregateAppUsefulness(affinities, emptyMap(), minEvents = 5.0)
        assertEquals(listOf("useful", "noisy"), usefulness.map { it.packageName })
    }

    @Test
    fun `app usefulness with no recorded opens treats time to click as maximally slow`() {
        val affinities = listOf(affinity("a", "chat", opens = 0.0, dismissals = 5.0))
        val usefulness = aggregateAppUsefulness(affinities, emptyMap(), minEvents = 5.0)
        assertEquals(null, usefulness.single().avgTimeToClickMs)
        assertEquals(0, usefulness.single().score)
    }

    @Test
    fun `app usefulness carries the critical share through to the score`() {
        val affinities = listOf(affinity("a", "chat", opens = 3.0, dismissals = 2.0))
        val usefulness = aggregateAppUsefulness(affinities, mapOf("a" to 0.5), minEvents = 5.0)
        assertEquals(0.5, usefulness.single().criticalShare, 0.0001)
    }

    @Test
    fun `app usefulness score matches the weighted formula for known inputs`() {
        // ctr = dismissRate = 0.5, criticalShare = 0.5, время до клика — ровно половина потолка:
        // 0.4*0.5 + 0.2*0.5 + 0.2*0.5 + 0.2*0.5 = 0.5 -> 50.
        val affinities = listOf(affinity("a", "chat", opens = 5.0, dismissals = 5.0))
        val halfOfCeiling = 12 * 60 * 60 * 1000L // половина MAX_TIME_TO_CLICK_MS (24ч)

        val usefulness = aggregateAppUsefulness(
            affinities,
            criticalShareByPackage = mapOf("a" to 0.5),
            avgTimeToClickByPackage = mapOf("a" to halfOfCeiling),
            minEvents = 5.0,
        )

        assertEquals(50, usefulness.single().score)
    }

    @Test
    fun `app usefulness clamps the time to click contribution at the max threshold`() {
        val affinities = listOf(affinity("a", "chat", opens = 5.0, dismissals = 0.0))
        val ceiling = 24 * 60 * 60 * 1000L

        val atCeiling = aggregateAppUsefulness(affinities, emptyMap(), mapOf("a" to ceiling), minEvents = 5.0).single()
        val wayBeyondCeiling = aggregateAppUsefulness(affinities, emptyMap(), mapOf("a" to ceiling * 10), minEvents = 5.0).single()

        assertEquals(atCeiling.score, wayBeyondCeiling.score)
    }
}
