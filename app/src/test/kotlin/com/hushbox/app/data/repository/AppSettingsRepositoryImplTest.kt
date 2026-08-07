package com.hushbox.app.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppSettingsRepositoryImplTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: AppSettingsRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = AppSettingsRepositoryImpl(database.appSettingsDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `getPinnedPriority returns null before any override was set`() = runTest {
        assertEquals(null, repository.getPinnedPriority("com.example.app"))
    }

    @Test
    fun `setPinnedPriority makes getPinnedPriority return the pinned value`() = runTest {
        repository.setPinnedPriority("com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        assertEquals(Priority.IMPORTANT, repository.getPinnedPriority("com.example.app"))
    }

    @Test
    fun `setPinnedPriority overwrites a previously pinned value for the same package`() = runTest {
        repository.setPinnedPriority("com.example.app", Priority.LOW, timestamp = 1_000)
        repository.setPinnedPriority("com.example.app", Priority.CRITICAL, timestamp = 2_000)

        assertEquals(Priority.CRITICAL, repository.getPinnedPriority("com.example.app"))
    }

    @Test
    fun `clearPinnedPriority resets getPinnedPriority back to null`() = runTest {
        repository.setPinnedPriority("com.example.app", Priority.LOW, timestamp = 1_000)

        repository.clearPinnedPriority("com.example.app")

        assertEquals(null, repository.getPinnedPriority("com.example.app"))
    }

    @Test
    fun `pinned priority is scoped per package`() = runTest {
        repository.setPinnedPriority("com.example.app", Priority.LOW, timestamp = 1_000)

        assertEquals(null, repository.getPinnedPriority("com.example.other"))
    }
}
