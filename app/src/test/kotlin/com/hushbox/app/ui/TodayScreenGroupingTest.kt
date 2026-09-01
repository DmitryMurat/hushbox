package com.hushbox.app.ui

import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.notification.Priority
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Группировка по приоритету, вынесенная из [TodayScreen] в [groupNotificationsByPriority] —
 * считается один раз на все вкладки, поэтому проверяется как чистая функция без Compose.
 */
class TodayScreenGroupingTest {

    private fun item(id: Long, priority: Priority, isRead: Boolean) = NotificationListItem(
        notification = NotificationEntity(
            id = id,
            notificationKey = "key-$id",
            packageName = "com.example.app",
            title = "Title",
            text = "Text",
            postedAt = id,
            isRead = isRead,
        ),
        priority = priority,
        affinityScore = null,
        reasons = emptyList(),
        isPinned = false,
        appCategory = null,
        channelImportance = null,
        removalReasonLabel = null,
        channelId = null,
    )

    @Test
    fun `groups items by priority`() {
        val important = item(1, Priority.IMPORTANT, isRead = false)
        val low = item(2, Priority.LOW, isRead = false)

        val result = groupNotificationsByPriority(listOf(important, low))

        assertEquals(listOf(important), result[Priority.IMPORTANT])
        assertEquals(listOf(low), result[Priority.LOW])
    }

    @Test
    fun `keeps read and unread items`() {
        val unread = item(1, Priority.IMPORTANT, isRead = false)
        val read = item(2, Priority.IMPORTANT, isRead = true)

        val result = groupNotificationsByPriority(listOf(unread, read))

        assertEquals(setOf(unread, read), result[Priority.IMPORTANT]?.toSet())
    }

    @Test
    fun `a priority with no matching items is simply absent from the map`() {
        val result = groupNotificationsByPriority(emptyList())

        assertEquals(null, result[Priority.CRITICAL])
    }
}
