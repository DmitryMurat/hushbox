package com.hushbox.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        notificationDao = database.notificationDao()
        eventDao = database.notificationEventDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun insertNotification(key: String): Long = notificationDao.upsert(
        NotificationEntity(notificationKey = key, packageName = "com.example.app", title = "Title", text = "Text", postedAt = 1_000),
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
}
