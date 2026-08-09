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
    fun `empty list produces zeroed stats`() {
        val stats = aggregateEventStats(emptyList())
        assertEquals(emptyList<AppCount>(), stats.topApps)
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
