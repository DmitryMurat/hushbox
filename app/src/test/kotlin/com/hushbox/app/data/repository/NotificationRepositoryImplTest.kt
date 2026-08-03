package com.hushbox.app.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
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
class NotificationRepositoryImplTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `recordEventForKey appends an event for a known notification`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1"))

        repository.recordEventForKey("key-1", NotificationEventType.REMOVED, timestamp = 4_000)

        val events = database.notificationEventDao().observeFor(id).first()
        assertEquals(1, events.size)
        assertEquals(NotificationEventType.REMOVED, events.single().eventType)
        assertEquals(4_000L, events.single().timestamp)
    }

    @Test
    fun `recordEventForKey is a no-op for an unknown notification`() = runTest {
        // Doesn't throw, and doesn't create a dangling event.
        repository.recordEventForKey("never-posted", NotificationEventType.REMOVED, timestamp = 4_000)

        val all = repository.observeAll().first()
        assertTrue(all.isEmpty())
    }

    @Test
    fun `upsert delegates to the dao and is visible via observeAll`() = runTest {
        repository.upsert(sampleNotification(key = "key-1"))

        val all = repository.observeAll().first()
        assertEquals(1, all.size)
        assertEquals("key-1", all.single().notificationKey)
    }

    private fun sampleNotification(key: String) = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = "Title",
        text = "Text",
        postedAt = 1_000,
    )
}
