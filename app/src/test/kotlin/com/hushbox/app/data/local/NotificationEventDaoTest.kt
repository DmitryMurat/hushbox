package com.hushbox.app.data.local

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NotificationEventDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var notificationDao: NotificationDao
    private lateinit var eventDao: NotificationEventDao

    @Before
    fun setUp() {
        database = createInMemoryTestDatabase()
        notificationDao = database.notificationDao()
        eventDao = database.notificationEventDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun insertNotification(key: String, packageName: String = "com.example.app", postedAt: Long = 1_000): Long =
        notificationDao.upsert(
            NotificationEntity(notificationKey = key, packageName = packageName, title = "Title", text = "Text", postedAt = postedAt),
        )

    @Test
    fun `observeLastReasonByNotificationId returns the most recent non-null reasonCode per notification`() = runTest {
        val id = insertNotification("key-1")
        eventDao.insert(NotificationEventEntity(notificationId = id, eventType = NotificationEventType.REMOVED, timestamp = 1_000, reasonCode = 1))
        eventDao.insert(NotificationEventEntity(notificationId = id, eventType = NotificationEventType.REMOVED, timestamp = 2_000, reasonCode = 2))

        val rows = eventDao.observeLastReasonByNotificationId().first()

        assertEquals(listOf(LastReasonRow(id, 2)), rows)
    }

    @Test
    fun `observeLastReasonByNotificationId ignores events without a reasonCode`() = runTest {
        val id = insertNotification("key-1")
        eventDao.insert(NotificationEventEntity(notificationId = id, eventType = NotificationEventType.POSTED, timestamp = 1_000, reasonCode = null))

        val rows = eventDao.observeLastReasonByNotificationId().first()

        assertEquals(emptyList<LastReasonRow>(), rows)
    }

    @Test
    fun `observeLastReasonByNotificationId returns one row per notification`() = runTest {
        val first = insertNotification("key-1")
        val second = insertNotification("key-2")
        eventDao.insert(NotificationEventEntity(notificationId = first, eventType = NotificationEventType.REMOVED, timestamp = 1_000, reasonCode = 1))
        eventDao.insert(NotificationEventEntity(notificationId = second, eventType = NotificationEventType.REMOVED, timestamp = 1_000, reasonCode = 3))

        val rows = eventDao.observeLastReasonByNotificationId().first()

        assertEquals(setOf(LastReasonRow(first, 1), LastReasonRow(second, 3)), rows.toSet())
    }

    @Test
    fun `observeAvgTimeToClickByPackage returns the delay between postedAt and the OPENED timestamp`() = runTest {
        val id = insertNotification("key-1", postedAt = 1_000)
        eventDao.insert(NotificationEventEntity(notificationId = id, eventType = NotificationEventType.OPENED, timestamp = 1_500))

        val rows = eventDao.observeAvgTimeToClickByPackage().first()

        assertEquals(listOf(AvgTimeToClickRow("com.example.app", 500.0)), rows)
    }

    @Test
    fun `observeAvgTimeToClickByPackage averages several OPENED events of the same package`() = runTest {
        val first = insertNotification("key-1", postedAt = 1_000)
        val second = insertNotification("key-2", postedAt = 1_000)
        eventDao.insert(NotificationEventEntity(notificationId = first, eventType = NotificationEventType.OPENED, timestamp = 1_100))
        eventDao.insert(NotificationEventEntity(notificationId = second, eventType = NotificationEventType.OPENED, timestamp = 1_300))

        val rows = eventDao.observeAvgTimeToClickByPackage().first()

        assertEquals(listOf(AvgTimeToClickRow("com.example.app", 200.0)), rows)
    }

    @Test
    fun `observeAvgTimeToClickByPackage ignores events other than OPENED`() = runTest {
        val id = insertNotification("key-1", postedAt = 1_000)
        eventDao.insert(NotificationEventEntity(notificationId = id, eventType = NotificationEventType.POSTED, timestamp = 1_000))
        eventDao.insert(NotificationEventEntity(notificationId = id, eventType = NotificationEventType.DISMISSED, timestamp = 9_000))

        val rows = eventDao.observeAvgTimeToClickByPackage().first()

        assertEquals(emptyList<AvgTimeToClickRow>(), rows)
    }

    @Test
    fun `observeAvgTimeToClickByPackage keeps packages separate`() = runTest {
        val a = insertNotification("key-a", packageName = "com.example.a", postedAt = 1_000)
        val b = insertNotification("key-b", packageName = "com.example.b", postedAt = 1_000)
        eventDao.insert(NotificationEventEntity(notificationId = a, eventType = NotificationEventType.OPENED, timestamp = 1_100))
        eventDao.insert(NotificationEventEntity(notificationId = b, eventType = NotificationEventType.OPENED, timestamp = 1_900))

        val rows = eventDao.observeAvgTimeToClickByPackage().first()

        assertEquals(
            setOf(AvgTimeToClickRow("com.example.a", 100.0), AvgTimeToClickRow("com.example.b", 900.0)),
            rows.toSet(),
        )
    }

    @Test
    fun `observeAvgTimeToClickByPackage is empty when there are no OPENED events at all`() = runTest {
        insertNotification("key-1")

        val rows = eventDao.observeAvgTimeToClickByPackage().first()

        assertEquals(emptyList<AvgTimeToClickRow>(), rows)
    }
}
