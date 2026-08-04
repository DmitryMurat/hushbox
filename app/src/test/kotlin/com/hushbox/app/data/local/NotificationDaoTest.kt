package com.hushbox.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NotificationDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var dao: NotificationDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        dao = database.notificationDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `upsert inserts a new row for an unknown key`() = runTest {
        val id = dao.upsert(sampleNotification(key = "key-1"))

        val stored = dao.observeAll().first().single()
        assertEquals(id, stored.id)
        assertEquals("key-1", stored.notificationKey)
    }

    @Test
    fun `upsert inserts a new row for the same key when the content differs`() = runTest {
        val firstId = dao.upsert(sampleNotification(key = "key-1", title = "Original title"))
        val secondId = dao.upsert(sampleNotification(key = "key-1", title = "Updated title", postedAt = 2_000))

        assertNotEquals(firstId, secondId)
        val all = dao.observeAll().first()
        assertEquals(2, all.size)
        assertEquals(setOf("Original title", "Updated title"), all.map { it.title }.toSet())
    }

    @Test
    fun `upsert updates the existing row in place when the content is unchanged`() = runTest {
        val firstId = dao.upsert(sampleNotification(key = "key-1", title = "Same title"))
        val secondId = dao.upsert(sampleNotification(key = "key-1", title = "Same title", postedAt = 2_000))

        assertEquals(firstId, secondId)
        val all = dao.observeAll().first()
        assertEquals(1, all.size)
        assertEquals(2_000L, all.single().postedAt)
    }

    @Test
    fun `findIdByKey returns the most recently inserted row for a key with multiple messages`() = runTest {
        dao.upsert(sampleNotification(key = "key-1", title = "First message"))
        val secondId = dao.upsert(sampleNotification(key = "key-1", title = "Second message", postedAt = 2_000))

        assertEquals(secondId, dao.findIdByKey("key-1"))
    }

    @Test
    fun `upsert leaves the previous row's isRead untouched when a new message is inserted`() = runTest {
        val id = dao.insert(sampleNotification(key = "key-1").copy(isRead = true))

        val newId = dao.upsert(sampleNotification(key = "key-1", title = "Updated title", postedAt = 3_000))

        val all = dao.observeAll().first()
        assertEquals(true, all.single { it.id == id }.isRead)
        assertEquals(false, all.single { it.id == newId }.isRead)
    }

    @Test
    fun `upsert keeps isRead when the notification is re-posted unchanged`() = runTest {
        val id = dao.insert(sampleNotification(key = "key-1").copy(isRead = true))

        dao.upsert(sampleNotification(key = "key-1", postedAt = 3_000))

        val stored = dao.observeAll().first().single { it.id == id }
        assertEquals(true, stored.isRead)
    }

    @Test
    fun `observeAll orders by postedAt descending`() = runTest {
        dao.upsert(sampleNotification(key = "key-old", postedAt = 1_000))
        dao.upsert(sampleNotification(key = "key-new", postedAt = 5_000))

        val all = dao.observeAll().first()
        assertEquals(listOf("key-new", "key-old"), all.map { it.notificationKey })
    }

    @Test
    fun `findIdByKey returns null for an unknown key`() = runTest {
        assertNull(dao.findIdByKey("does-not-exist"))
    }

    @Test
    fun `findIdByKey returns the id once the notification exists`() = runTest {
        val id = dao.upsert(sampleNotification(key = "key-1"))
        assertNotNull(dao.findIdByKey("key-1"))
        assertEquals(id, dao.findIdByKey("key-1"))
    }

    private fun sampleNotification(
        key: String,
        title: String? = "Title",
        text: String? = "Text",
        postedAt: Long = 1_000,
    ) = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = title,
        text = text,
        postedAt = postedAt,
    )
}
