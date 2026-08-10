package com.hushbox.app.notification

import com.hushbox.app.data.local.AppAffinityEntity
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
        val stats = aggregateEventStats(emptyList())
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
        val stats = aggregateEventStats(emptyList(), affinities = affinities, minDismissals = 5.0)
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
        val stats = aggregateEventStats(emptyList(), affinities = affinities, topDismissedChannelsLimit = 3, minDismissals = 5.0)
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
        val stats = aggregateEventStats(items, topAppsLimit = 2)
        assertEquals(listOf(AppCount("a", 3), AppCount("b", 2)), stats.topApps)
    }
}
