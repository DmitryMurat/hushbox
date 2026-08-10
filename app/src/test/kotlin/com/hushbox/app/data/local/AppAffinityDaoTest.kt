package com.hushbox.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppAffinityDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var dao: AppAffinityDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            // Room's default invalidation-tracker executor is a real background thread that can
            // outlive the test's Robolectric sandbox; forcing it synchronous avoids that race.
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        dao = database.appAffinityDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `find returns null for a package with no recorded affinity`() = runTest {
        assertNull(dao.find("com.example.unknown", "messages"))
    }

    @Test
    fun `incrementOpen creates a row with score 1 for a first open`() = runTest {
        dao.incrementOpen("com.example.app", "messages", timestamp = 1_000)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(1.0, stored?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, stored?.dismissals ?: -1.0, 0.0001)
        assertEquals(1.0, stored?.score ?: -1.0, 0.0001)
    }

    @Test
    fun `incrementDismiss creates a row with score 0 for a first dismissal`() = runTest {
        dao.incrementDismiss("com.example.app", "messages", timestamp = 1_000)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(0.0, stored?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, stored?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.0, stored?.score ?: -1.0, 0.0001)
    }

    @Test
    fun `mixed opens and dismissals accumulate into the running score`() = runTest {
        // Таймстемпы близки друг к другу (секунды) — затухание за 30-дневный период
        // полураспада пренебрежимо мало, счётчики накапливаются почти как целые.
        dao.incrementOpen("com.example.app", "messages", timestamp = 1_000)
        dao.incrementOpen("com.example.app", "messages", timestamp = 2_000)
        dao.incrementDismiss("com.example.app", "messages", timestamp = 3_000)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(2.0, stored?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, stored?.dismissals ?: -1.0, 0.0001)
        assertEquals(2.0 / 3.0, stored?.score ?: -1.0, 0.0001)
        assertEquals(3_000L, stored?.updatedAt)
    }

    @Test
    fun `incrementOpen decays existing counts by half after one half-life`() = runTest {
        val dayMs = 24 * 60 * 60 * 1000L
        dao.incrementOpen("com.example.app", "messages", timestamp = 0)
        dao.incrementDismiss("com.example.app", "messages", timestamp = 0)

        dao.incrementOpen("com.example.app", "messages", timestamp = 30 * dayMs)

        val stored = dao.find("com.example.app", "messages")
        // opens: 1 * 0.5 (decay) + 1 (new event) = 1.5; dismissals: 1 * 0.5 = 0.5
        assertEquals(1.5, stored?.opens ?: -1.0, 0.001)
        assertEquals(0.5, stored?.dismissals ?: -1.0, 0.001)
    }

    @Test
    fun `incrementOpen does not decay counts when there is no prior row`() = runTest {
        dao.incrementOpen("com.example.app", "messages", timestamp = Long.MAX_VALUE / 2)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(1.0, stored?.opens ?: -1.0, 0.0001)
    }

    @Test
    fun `affinity is tracked independently per package`() = runTest {
        dao.incrementOpen("com.example.a", "messages", timestamp = 1_000)
        dao.incrementDismiss("com.example.b", "messages", timestamp = 1_000)

        assertEquals(1.0, dao.find("com.example.a", "messages")?.score ?: -1.0, 0.0001)
        assertEquals(0.0, dao.find("com.example.b", "messages")?.score ?: -1.0, 0.0001)
    }

    @Test
    fun `affinity is tracked independently per channel within the same package`() = runTest {
        dao.incrementOpen("com.example.app", "messages", timestamp = 1_000)
        dao.incrementDismiss("com.example.app", "promotions", timestamp = 1_000)

        assertEquals(1.0, dao.find("com.example.app", "messages")?.score ?: -1.0, 0.0001)
        assertEquals(0.0, dao.find("com.example.app", "promotions")?.score ?: -1.0, 0.0001)
    }

    @Test
    fun `decrementOpen undoes a matching incrementOpen`() = runTest {
        dao.incrementOpen("com.example.app", "messages", timestamp = 1_000)

        dao.decrementOpen("com.example.app", "messages", timestamp = 2_000)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(0.0, stored?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, stored?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.5, stored?.score ?: -1.0, 0.0001)
        assertEquals(2_000L, stored?.updatedAt)
    }

    @Test
    fun `decrementDismiss undoes a matching incrementDismiss`() = runTest {
        dao.incrementDismiss("com.example.app", "messages", timestamp = 1_000)

        dao.decrementDismiss("com.example.app", "messages", timestamp = 2_000)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(0.0, stored?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, stored?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.5, stored?.score ?: -1.0, 0.0001)
    }

    @Test
    fun `decrementOpen does not go below zero or touch dismissals`() = runTest {
        dao.incrementDismiss("com.example.app", "messages", timestamp = 1_000)

        dao.decrementOpen("com.example.app", "messages", timestamp = 2_000)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(0.0, stored?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, stored?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.0, stored?.score ?: -1.0, 0.0001)
    }

    @Test
    fun `decrementDismiss does not go below zero or touch opens`() = runTest {
        dao.incrementOpen("com.example.app", "messages", timestamp = 1_000)

        dao.decrementDismiss("com.example.app", "messages", timestamp = 2_000)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(1.0, stored?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, stored?.dismissals ?: -1.0, 0.0001)
        assertEquals(1.0, stored?.score ?: -1.0, 0.0001)
    }

    @Test
    fun `decrementOpen is a no-op when there is no recorded affinity`() = runTest {
        dao.decrementOpen("com.example.app", "messages", timestamp = 1_000)

        assertNull(dao.find("com.example.app", "messages"))
    }

    @Test
    fun `decrementDismiss is a no-op when there is no recorded affinity`() = runTest {
        dao.decrementDismiss("com.example.app", "messages", timestamp = 1_000)

        assertNull(dao.find("com.example.app", "messages"))
    }

    @Test
    fun `incrementOpen with a custom magnitude adds a fractional amount instead of a full event`() = runTest {
        dao.incrementOpen("com.example.app", "messages", timestamp = 1_000, magnitude = 0.3)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(0.3, stored?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, stored?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `incrementDismiss with a custom magnitude adds a fractional amount instead of a full event`() = runTest {
        dao.incrementDismiss("com.example.app", "messages", timestamp = 1_000, magnitude = 0.3)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(0.0, stored?.opens ?: -1.0, 0.0001)
        assertEquals(0.3, stored?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `decrementOpen with a custom magnitude subtracts a fractional amount instead of a full event`() = runTest {
        dao.incrementOpen("com.example.app", "messages", timestamp = 1_000)

        dao.decrementOpen("com.example.app", "messages", timestamp = 2_000, magnitude = 0.3)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(0.7, stored?.opens ?: -1.0, 0.0001)
    }

    @Test
    fun `decrementDismiss with a custom magnitude subtracts a fractional amount instead of a full event`() = runTest {
        dao.incrementDismiss("com.example.app", "messages", timestamp = 1_000)

        dao.decrementDismiss("com.example.app", "messages", timestamp = 2_000, magnitude = 0.3)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(0.7, stored?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `omitting magnitude still behaves like a full 1_0 event`() = runTest {
        dao.incrementOpen("com.example.app", "messages", timestamp = 1_000)

        val stored = dao.find("com.example.app", "messages")
        assertEquals(1.0, stored?.opens ?: -1.0, 0.0001)
    }
}
