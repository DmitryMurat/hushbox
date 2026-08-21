package com.hushbox.app.notification

import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.ui.NotificationListItem
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test

class StatisticsTest {

    private val zoneId = ZoneId.systemDefault()

    private fun item(packageName: String, hour: Int, priority: Priority, day: Int = 1): NotificationListItem {
        val postedAt = Calendar.getInstance().apply {
            set(2026, Calendar.JANUARY, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val entity = NotificationEntity(
            id = 0,
            notificationKey = "$packageName-$day-$hour-${priority.name}",
            packageName = packageName,
            title = "title",
            text = "text",
            postedAt = postedAt,
        )
        return NotificationListItem(
            notification = entity,
            priority = priority,
            affinityScore = null,
            reasons = emptyList(),
            isPinned = false,
            appCategory = null,
            channelImportance = null,
            removalReasonLabel = null,
            channelId = null,
        )
    }

    private fun millisOn(day: Int, hour: Int = 12) = Calendar.getInstance().apply {
        set(2026, Calendar.JANUARY, day, hour, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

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
    fun `empty list produces zeroed stats`() {
        val stats = aggregateStatistics(emptyList())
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
        val stats = aggregateStatistics(emptyList(), affinities = affinities, minDismissals = 5.0)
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
        val stats = aggregateStatistics(emptyList(), affinities = affinities, topDismissedChannelsLimit = 3, minDismissals = 5.0)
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
    fun `top apps sorted by count descending and limited`() {
        val items = listOf(
            item("a", 1, Priority.LOW),
            item("a", 2, Priority.LOW),
            item("a", 3, Priority.LOW),
            item("b", 1, Priority.LOW),
            item("b", 2, Priority.LOW),
            item("c", 1, Priority.LOW),
        )
        val stats = aggregateStatistics(items, topAppsLimit = 2)
        assertEquals(listOf(AppCount("a", 3), AppCount("b", 2)), stats.topApps)
    }

    @Test
    fun `hidden per day counts only LOW priority items and fills days without events with zero`() {
        val items = listOf(
            item("a", hour = 9, priority = Priority.LOW, day = 1),
            item("a", hour = 10, priority = Priority.LOW, day = 1),
            item("b", hour = 9, priority = Priority.LOW, day = 3),
            item("a", hour = 9, priority = Priority.IMPORTANT, day = 2),
            item("a", hour = 9, priority = Priority.SYSTEM, day = 2),
            item("a", hour = 9, priority = Priority.CRITICAL, day = 2),
        )
        val now = millisOn(day = 3)

        val stats = aggregateStatistics(items, windowDays = 3, now = now, zoneId = zoneId)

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
    fun `hidden per day is empty list only when window has no days`() {
        val stats = aggregateStatistics(emptyList(), windowDays = 1, now = millisOn(day = 1), zoneId = zoneId)
        assertEquals(listOf(DailyHiddenCount(LocalDate.of(2026, 1, 1), 0)), stats.hiddenPerDay)
    }

    @Test
    fun `app usefulness excludes packages below the minimum event count`() {
        val affinities = listOf(
            // 4 события суммарно — не набрал порог
            affinity("a", "chat", opens = 3.0, dismissals = 1.0),
            affinity("b", "chat", opens = 3.0, dismissals = 2.0),
        )
        val usefulness = aggregateAppUsefulness(emptyList(), affinities, minEvents = 5.0)
        assertEquals(listOf("b"), usefulness.map { it.packageName })
    }

    @Test
    fun `app usefulness sums engagement across channels of the same package`() {
        val affinities = listOf(
            affinity("a", "chat", opens = 4.0, dismissals = 0.0),
            affinity("a", "promo", opens = 0.0, dismissals = 4.0),
        )
        val usefulness = aggregateAppUsefulness(emptyList(), affinities, minEvents = 5.0)
        assertEquals(1, usefulness.size)
        assertEquals(0.5, usefulness.single().ctr, 0.0001)
    }

    @Test
    fun `app usefulness is sorted by score descending`() {
        val affinities = listOf(
            affinity("noisy", "chat", opens = 1.0, dismissals = 9.0),
            affinity("useful", "chat", opens = 9.0, dismissals = 1.0),
        )
        val usefulness = aggregateAppUsefulness(emptyList(), affinities, minEvents = 5.0)
        assertEquals(listOf("useful", "noisy"), usefulness.map { it.packageName })
    }

    @Test
    fun `app usefulness with no recorded opens treats time to click as maximally slow`() {
        val affinities = listOf(affinity("a", "chat", opens = 0.0, dismissals = 5.0))
        val usefulness = aggregateAppUsefulness(emptyList(), affinities, minEvents = 5.0)
        assertEquals(null, usefulness.single().avgTimeToClickMs)
        assertEquals(0, usefulness.single().score)
    }

    @Test
    fun `app usefulness critical share counts manually marked important notifications`() {
        val affinities = listOf(affinity("a", "chat", opens = 3.0, dismissals = 2.0))
        val items = listOf(
            item("a", 1, Priority.IMPORTANT).copy(notification = item("a", 1, Priority.IMPORTANT).notification.copy(correctedPriority = Priority.IMPORTANT)),
            item("a", 2, Priority.LOW),
        )
        val usefulness = aggregateAppUsefulness(items, affinities, minEvents = 5.0)
        assertEquals(0.5, usefulness.single().criticalShare, 0.0001)
    }

    @Test
    fun `app usefulness score matches the weighted formula for known inputs`() {
        // ctr = dismissRate = 0.5, criticalShare = 0.5, время до клика — ровно половина потолка:
        // 0.4*0.5 + 0.2*0.5 + 0.2*0.5 + 0.2*0.5 = 0.5 -> 50.
        val affinities = listOf(affinity("a", "chat", opens = 5.0, dismissals = 5.0))
        val important = item("a", 1, Priority.IMPORTANT)
            .let { it.copy(notification = it.notification.copy(correctedPriority = Priority.IMPORTANT)) }
        val normal = item("a", 2, Priority.LOW)
        val halfOfCeiling = 12 * 60 * 60 * 1000L // половина MAX_TIME_TO_CLICK_MS (24ч)

        val usefulness = aggregateAppUsefulness(
            listOf(important, normal),
            affinities,
            avgTimeToClickByPackage = mapOf("a" to halfOfCeiling),
            minEvents = 5.0,
        )

        assertEquals(50, usefulness.single().score)
    }

    @Test
    fun `app usefulness clamps the time to click contribution at the max threshold`() {
        val affinities = listOf(affinity("a", "chat", opens = 5.0, dismissals = 0.0))
        val ceiling = 24 * 60 * 60 * 1000L

        val atCeiling = aggregateAppUsefulness(emptyList(), affinities, mapOf("a" to ceiling), minEvents = 5.0).single()
        val wayBeyondCeiling = aggregateAppUsefulness(emptyList(), affinities, mapOf("a" to ceiling * 10), minEvents = 5.0).single()

        assertEquals(atCeiling.score, wayBeyondCeiling.score)
    }

    @Test
    fun `hidden per day starts at the first notification in the DB, not the start of the window`() {
        val items = listOf(
            // приложение стоит только 3 дня — записей за day 1 и 2 в БД нет вовсе
            item("a", hour = 9, priority = Priority.IMPORTANT, day = 3),
            item("a", hour = 9, priority = Priority.LOW, day = 4),
            item("a", hour = 9, priority = Priority.LOW, day = 5),
        )
        val now = millisOn(day = 5)

        val stats = aggregateStatistics(items, windowDays = 5, now = now, zoneId = zoneId)

        assertEquals(
            listOf(
                DailyHiddenCount(LocalDate.of(2026, 1, 3), 0),
                DailyHiddenCount(LocalDate.of(2026, 1, 4), 1),
                DailyHiddenCount(LocalDate.of(2026, 1, 5), 1),
            ),
            stats.hiddenPerDay,
        )
    }
}
