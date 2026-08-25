package com.hushbox.app.notification

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val DAY_MS = 24 * 60 * 60 * 1000L

@RunWith(RobolectricTestRunner::class)
class NotificationRetentionRunnerTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var retentionStore: RetentionStore
    private lateinit var runner: NotificationRetentionRunner

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        val classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
        )
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
            ClassifierFeedbackUseCase(database.notificationDao(), NotificationEventRepositoryImpl(database.notificationEventDao()), classifierDataRepository),
        )
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("hushbox_retention", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        retentionStore = RetentionStore(context)
        runner = NotificationRetentionRunner(repository, retentionStore, CoroutineScope(SupervisorJob()))
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `pruneIfDue deletes notifications older than retentionDays and records lastPruneAt`() = runTest {
        val now = 100 * DAY_MS
        database.notificationDao().upsert(sampleNotification(key = "old", postedAt = now - 31 * DAY_MS))
        database.notificationDao().upsert(sampleNotification(key = "recent", postedAt = now - 1 * DAY_MS))
        retentionStore.setRetentionDays(30)

        runner.pruneIfDue(now)

        val remaining = repository.observeAll().first()
        assertEquals(listOf("recent"), remaining.map { it.notificationKey })
        assertEquals(now, retentionStore.lastPruneAt)
    }

    @Test
    fun `pruneIfDue is a no-op when it already ran within the last day`() = runTest {
        val now = 100 * DAY_MS
        database.notificationDao().upsert(sampleNotification(key = "old", postedAt = now - 31 * DAY_MS))
        retentionStore.setRetentionDays(30)
        retentionStore.lastPruneAt = now - (DAY_MS / 2)

        runner.pruneIfDue(now)

        assertEquals(1, repository.observeAll().first().size)
    }

    @Test
    fun `pruneIfDue runs when it never ran before`() = runTest {
        val now = 100 * DAY_MS
        database.notificationDao().upsert(sampleNotification(key = "old", postedAt = now - 31 * DAY_MS))
        retentionStore.setRetentionDays(30)

        runner.pruneIfDue(now)

        assertTrue(repository.observeAll().first().isEmpty())
    }

    private fun sampleNotification(key: String, postedAt: Long) = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = "Title",
        text = "Text",
        postedAt = postedAt,
    )
}
