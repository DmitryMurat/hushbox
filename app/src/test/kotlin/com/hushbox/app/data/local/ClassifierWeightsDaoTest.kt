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
class ClassifierWeightsDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var dao: ClassifierWeightsDao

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
        dao = database.classifierWeightsDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `get returns null before any weights are saved`() = runTest {
        assertNull(dao.get())
    }

    @Test
    fun `upsert then get round-trips the singleton row`() = runTest {
        dao.upsert(ClassifierWeightsEntity.DEFAULT.copy(updatedAt = 1_000))

        val stored = dao.get()
        assertEquals(ClassifierWeightsEntity.DEFAULT.wBias, stored?.wBias ?: Double.NaN, 0.0001)
        assertEquals(ClassifierWeightsEntity.DEFAULT.wChannelImportance, stored?.wChannelImportance ?: Double.NaN, 0.0001)
        assertEquals(1_000L, stored?.updatedAt)
    }

    @Test
    fun `upsert replaces the single row rather than adding a new one`() = runTest {
        dao.upsert(ClassifierWeightsEntity.DEFAULT.copy(wBias = 0.1, updatedAt = 1_000))
        dao.upsert(ClassifierWeightsEntity.DEFAULT.copy(wBias = 0.9, updatedAt = 2_000))

        val stored = dao.get()
        assertEquals(0.9, stored?.wBias ?: Double.NaN, 0.0001)
        assertEquals(2_000L, stored?.updatedAt)
    }
}
