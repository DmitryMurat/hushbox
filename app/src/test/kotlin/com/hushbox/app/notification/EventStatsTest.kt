package com.hushbox.app.notification

import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.ui.NotificationListItem
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test

class EventStatsTest {

    private fun item(packageName: String, hour: Int, priority: Priority): NotificationListItem {
        val postedAt = Calendar.getInstance().apply {
            set(2026, Calendar.JANUARY, 1, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val entity = NotificationEntity(
            id = 0,
            notificationKey = "$packageName-$hour-${priority.name}",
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

    @Test
    fun `empty list produces zeroed stats with 24 hour buckets`() {
        val stats = aggregateEventStats(emptyList())
        assertEquals(emptyList<AppCount>(), stats.topApps)
        assertEquals(24, stats.byHour.size)
        assertEquals(0, stats.priorityCounts.total)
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
        val stats = aggregateEventStats(items, topAppsLimit = 2)
        assertEquals(listOf(AppCount("a", 3), AppCount("b", 2)), stats.topApps)
    }

    @Test
    fun `hour buckets count notifications posted in that hour regardless of day`() {
        val items = listOf(item("a", 9, Priority.LOW), item("b", 9, Priority.IMPORTANT), item("a", 23, Priority.CRITICAL))
        val stats = aggregateEventStats(items)
        assertEquals(2, stats.byHour[9].count)
        assertEquals(1, stats.byHour[23].count)
        assertEquals(0, stats.byHour[0].count)
    }

    @Test
    fun `priority counts bucket by priority including system`() {
        val items = listOf(
            item("a", 1, Priority.CRITICAL),
            item("a", 2, Priority.IMPORTANT),
            item("a", 3, Priority.IMPORTANT),
            item("a", 4, Priority.LOW),
            item("a", 5, Priority.SYSTEM),
        )
        val stats = aggregateEventStats(items)
        assertEquals(PriorityCounts(critical = 1, important = 2, low = 1, system = 1), stats.priorityCounts)
        assertEquals(5, stats.priorityCounts.total)
    }
}
