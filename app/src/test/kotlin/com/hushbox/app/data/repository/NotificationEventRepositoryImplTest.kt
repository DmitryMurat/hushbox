package com.hushbox.app.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AvgTimeToClickRow
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NotificationEventRepositoryImplTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationEventRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = NotificationEventRepositoryImpl(database.notificationEventDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `recordEvent appends the event for the given notification`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification())

        repository.recordEvent(NotificationEventEntity(notificationId = id, eventType = NotificationEventType.POSTED, timestamp = 1_000))

        val events = database.notificationEventDao().observeFor(id).first()
        assertEquals(1, events.size)
        assertEquals(NotificationEventType.POSTED, events.single().eventType)
        assertEquals(1_000L, events.single().timestamp)
    }

    @Test
    fun `observeLastReasons reflects the most recent reasonCode per notification`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification())
        repository.recordEvent(
            NotificationEventEntity(notificationId = id, eventType = NotificationEventType.REMOVED, timestamp = 1_000, reasonCode = 1),
        )
        repository.recordEvent(
            NotificationEventEntity(notificationId = id, eventType = NotificationEventType.REMOVED, timestamp = 2_000, reasonCode = 2),
        )

        val lastReasons = repository.observeLastReasons().first()

        assertTrue(lastReasons.any { it.notificationId == id && it.reasonCode == 2 })
    }

    @Test
    fun `observeAvgTimeToClickByPackage delegates to the DAO`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification())
        repository.recordEvent(NotificationEventEntity(notificationId = id, eventType = NotificationEventType.OPENED, timestamp = 1_400))

        val rows = repository.observeAvgTimeToClickByPackage().first()

        assertEquals(listOf(AvgTimeToClickRow("com.example.app", 400.0)), rows)
    }

    private fun sampleNotification() = NotificationEntity(
        notificationKey = "key-1",
        packageName = "com.example.app",
        title = "Title",
        text = "Text",
        postedAt = 1_000,
    )
}
