package com.hushbox.app.ui

import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.notification.Priority
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Фильтр по тексту/пакету для экрана отладки ([DebugNotificationsViewModel.filterDebugNotifications])
 * — тот же критерий, что и SQL-фильтр истории ([com.hushbox.app.data.local.NotificationDao.pagingSource]),
 * но применяется к уже загруженному списку, поэтому проверяется без БД, чистой функцией.
 */
class DebugNotificationsViewModelFilterTest {

    private fun item(id: Long, packageName: String, title: String?, text: String?) = NotificationListItem(
        notification = NotificationEntity(
            id = id,
            notificationKey = "key-$id",
            packageName = packageName,
            title = title,
            text = text,
            postedAt = id,
        ),
        priority = Priority.IMPORTANT,
        affinityScore = null,
        reasons = emptyList(),
        isPinned = false,
        appCategory = null,
        channelImportance = null,
        removalReasonLabel = null,
        channelId = null,
    )

    @Test
    fun `no filters returns all items`() {
        val items = listOf(
            item(1, "com.a", "Hello", null),
            item(2, "com.b", null, "World"),
        )

        val result = DebugNotificationsViewModel.filterDebugNotifications(items, query = "", packageName = null)

        assertEquals(items, result)
    }

    @Test
    fun `query matches title or text case-insensitively`() {
        val items = listOf(
            item(1, "com.a", "Hello there", null),
            item(2, "com.b", null, "some HELLO text"),
            item(3, "com.c", "unrelated", "unrelated"),
        )

        val result = DebugNotificationsViewModel.filterDebugNotifications(items, query = "hello", packageName = null)

        assertEquals(listOf(items[0], items[1]), result)
    }

    @Test
    fun `package filter keeps only matching package`() {
        val items = listOf(
            item(1, "com.a", "one", null),
            item(2, "com.b", "two", null),
        )

        val result = DebugNotificationsViewModel.filterDebugNotifications(items, query = "", packageName = "com.b")

        assertEquals(listOf(items[1]), result)
    }

    @Test
    fun `query and package filter combine with AND`() {
        val items = listOf(
            item(1, "com.a", "match", null),
            item(2, "com.b", "match", null),
            item(3, "com.b", "no", null),
        )

        val result = DebugNotificationsViewModel.filterDebugNotifications(items, query = "match", packageName = "com.b")

        assertEquals(listOf(items[1]), result)
    }

    @Test
    fun `blank query does not filter out items with null title and text`() {
        val items = listOf(item(1, "com.a", null, null))

        val result = DebugNotificationsViewModel.filterDebugNotifications(items, query = "  ", packageName = null)

        assertEquals(items, result)
    }

    @Test
    fun `non-blank query excludes items with null title and text`() {
        val items = listOf(item(1, "com.a", null, null))

        val result = DebugNotificationsViewModel.filterDebugNotifications(items, query = "hello", packageName = null)

        assertEquals(emptyList<NotificationListItem>(), result)
    }
}
